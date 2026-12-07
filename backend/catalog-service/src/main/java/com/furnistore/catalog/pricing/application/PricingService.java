package com.furnistore.catalog.pricing.application;

import com.furnistore.catalog.pricing.api.event.PriceChanged;
import com.furnistore.catalog.pricing.domain.Price;
import com.furnistore.catalog.pricing.domain.PriceAmounts;
import com.furnistore.catalog.pricing.domain.PriceList;
import com.furnistore.catalog.pricing.domain.PriceListRepository;
import com.furnistore.catalog.pricing.domain.PriceRepository;
import com.furnistore.catalog.product.application.VariantService;
import com.furnistore.catalog.shared.application.Versions;
import com.furnistore.catalog.shared.domain.CatalogErrorCode;
import com.furnistore.catalog.tenancy.application.CatalogTenantCreated;
import com.furnistore.catalog.tenancy.application.CatalogTenants;
import com.furnistore.commons.core.error.CommonErrorCode;
import com.furnistore.commons.core.error.DomainException;
import com.furnistore.commons.core.error.ResourceNotFoundException;
import com.furnistore.commons.security.Permissions;
import com.furnistore.commons.security.TenantContext;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Price lists and prices (tenant-wide, in the tenant's currency). Costs are hidden from callers
 * without {@code price:manage} or {@code finance:read}, on every read.
 */
@Service
public class PricingService {

    public record PriceListCommand(String code, String nameEn, @Nullable String nameAr, boolean defaultList,
                                   @Nullable Long version) {
    }

    public record PriceCommand(UUID variantId, PriceAmounts amounts) {
    }

    public static final String RETAIL = "RETAIL";
    public static final int MAX_BATCH = 200;

    private final PriceListRepository lists;
    private final PriceRepository prices;
    private final VariantService variants;
    private final CatalogTenants tenants;
    private final ApplicationEventPublisher events;

    PricingService(PriceListRepository lists, PriceRepository prices, VariantService variants, CatalogTenants tenants,
                   ApplicationEventPublisher events) {
        this.lists = lists;
        this.prices = prices;
        this.variants = variants;
        this.tenants = tenants;
        this.events = events;
    }

    @Transactional(readOnly = true)
    public List<PriceListView> lists() {
        return lists.findAllByOrderByCodeAsc().stream().map(PriceListView::of).toList();
    }

    @Transactional(readOnly = true)
    public PriceListView list(UUID id) {
        return PriceListView.of(load(id));
    }

    /** A new list in the tenant's currency; if {@code defaultList}, it replaces the current default. */
    @Transactional
    public PriceListView create(PriceListCommand command) {
        var currency = tenants.current().currency();
        if (lists.findByCode(command.code()).isPresent()) {
            throw new DomainException(CatalogErrorCode.DUPLICATE_CODE, "A price list with code " + command.code() + " exists");
        }
        PriceList list = lists.saveAndFlush(new PriceList(command.code(), command.nameEn(), command.nameAr(), currency));
        if (command.defaultList()) {
            switchDefault(list);
        }
        return PriceListView.of(list);
    }

    /** Renames a list or makes it the default. To change the default, make another list the default. */
    @Transactional
    public PriceListView update(UUID id, PriceListCommand command) {
        PriceList list = load(id);
        Versions.require(list.getVersion(), command.version());
        if (!list.getCode().equals(command.code())) {
            throw new DomainException(CommonErrorCode.VALIDATION_FAILED, "A price list code cannot be changed");
        }
        if (list.isDefaultList() && !command.defaultList()) {
            throw new DomainException(CommonErrorCode.BUSINESS_RULE_VIOLATION,
                    "There must be a default price list; make another list the default instead");
        }
        list.rename(command.nameEn(), command.nameAr());
        lists.saveAndFlush(list);
        if (command.defaultList() && !list.isDefaultList()) {
            switchDefault(list);
        }
        return PriceListView.of(list);
    }

    @Transactional
    public PriceListView deactivate(UUID id) {
        PriceList list = load(id);
        list.deactivate();
        return PriceListView.of(lists.saveAndFlush(list));
    }

    @Transactional
    public PriceListView reactivate(UUID id) {
        PriceList list = load(id);
        list.reactivate();
        return PriceListView.of(lists.saveAndFlush(list));
    }

    /** Prices of a list, optionally for one variant. */
    @Transactional(readOnly = true)
    public Page<PriceView> prices(UUID listId, @Nullable UUID variantId, Pageable pageable) {
        load(listId);
        boolean withCost = canSeeCost();
        if (variantId != null) {
            List<PriceView> one = prices.findByPriceListIdAndVariantIdIn(listId, List.of(variantId)).stream()
                    .map(price -> PriceView.of(price, withCost)).toList();
            return new PageImpl<>(one, pageable, one.size());
        }
        return prices.findByPriceListId(listId, pageable).map(price -> PriceView.of(price, withCost));
    }

    /**
     * Sets prices of up to {@value #MAX_BATCH} variants in one list (create or replace), all or none.
     * Publishes {@code PriceChanged} for each price that changed.
     */
    @Transactional
    public List<PriceView> upsert(UUID listId, List<PriceCommand> commands) {
        if (commands.isEmpty() || commands.size() > MAX_BATCH) {
            throw new DomainException(CommonErrorCode.VALIDATION_FAILED, "Send 1 to " + MAX_BATCH + " prices at a time");
        }
        Set<UUID> variantIds = new HashSet<>();
        commands.forEach(command -> {
            if (!variantIds.add(command.variantId())) {
                throw new DomainException(CommonErrorCode.VALIDATION_FAILED, "A variant is listed twice");
            }
        });
        PriceList list = load(listId);
        list.requireActive();
        variants.requireExisting(variantIds);
        Map<UUID, Price> existing = prices.findByPriceListIdAndVariantIdIn(listId, variantIds).stream()
                .collect(Collectors.toMap(Price::getVariantId, Function.identity()));
        UUID tenantId = TenantContext.require().tenantId();
        List<Price> saved = new ArrayList<>();
        for (PriceCommand command : commands) {
            Price price = existing.get(command.variantId());
            PriceChanged.Change change;
            if (price == null) {
                price = new Price(listId, command.variantId(), list.getCurrency(), command.amounts());
                change = PriceChanged.Change.CREATED;
            } else if (price.differsFrom(command.amounts())) {
                price.set(command.amounts());
                change = PriceChanged.Change.UPDATED;
            } else {
                saved.add(price);
                continue;
            }
            price = prices.saveAndFlush(price);
            saved.add(price);
            PriceAmounts amounts = price.getAmounts();
            events.publishEvent(PriceChanged.now(change, tenantId, price.getId(), listId, list.getCode(),
                    list.isDefaultList(), price.getVariantId(), amounts.selling(), amounts.mrp(), amounts.minPrice()));
        }
        boolean withCost = canSeeCost();
        return saved.stream().map(price -> PriceView.of(price, withCost)).toList();
    }

    /** A variant's prices in every list. */
    @Transactional(readOnly = true)
    public List<PriceView> variantPrices(UUID variantId) {
        variants.productOf(variantId);
        boolean withCost = canSeeCost();
        return prices.findByVariantId(variantId).stream().map(price -> PriceView.of(price, withCost)).toList();
    }

    /** Prices of the given variants in the default list (what a till charges); variants without one are absent. */
    @Transactional(readOnly = true)
    public Map<UUID, PriceView> defaultPrices(Collection<UUID> variantIds) {
        if (variantIds.isEmpty()) {
            return Map.of();
        }
        boolean withCost = canSeeCost();
        return lists.findByDefaultListTrue()
                .map(list -> prices.findByPriceListIdAndVariantIdIn(list.getId(), variantIds).stream()
                        .collect(Collectors.toMap(Price::getVariantId, price -> PriceView.of(price, withCost))))
                .orElse(Map.of());
    }

    /** Every new tenant gets the default {@code RETAIL} list in its currency. */
    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    void on(CatalogTenantCreated event) {
        if (lists.findByCode(RETAIL).isPresent()) {
            return;
        }
        PriceList retail = new PriceList(RETAIL, "Retail", "التجزئة", event.currency());
        retail.makeDefault();
        lists.saveAndFlush(retail);
    }

    private void switchDefault(PriceList list) {
        list.requireActive();
        lists.findByDefaultListTrue().filter(current -> !current.getId().equals(list.getId())).ifPresent(current -> {
            current.clearDefault();
            lists.saveAndFlush(current);
        });
        list.makeDefault();
        lists.saveAndFlush(list);
    }

    static boolean canSeeCost() {
        TenantContext context = TenantContext.require();
        return context.hasPermission(Permissions.PRICE_MANAGE) || context.hasPermission(Permissions.FINANCE_READ);
    }

    private PriceList load(UUID id) {
        return lists.findById(id).orElseThrow(() -> new ResourceNotFoundException("Price list"));
    }
}
