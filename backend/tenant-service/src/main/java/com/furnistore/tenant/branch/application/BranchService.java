package com.furnistore.tenant.branch.application;

import com.furnistore.commons.core.error.CommonErrorCode;
import com.furnistore.commons.core.error.DomainException;
import com.furnistore.commons.core.error.ResourceNotFoundException;
import com.furnistore.commons.security.TenantContext;
import com.furnistore.tenant.branch.api.event.BranchChanged;
import com.furnistore.tenant.branch.api.event.LocationChanged;
import com.furnistore.tenant.branch.domain.Address;
import com.furnistore.tenant.branch.domain.Branch;
import com.furnistore.tenant.branch.domain.BranchRepository;
import com.furnistore.tenant.branch.domain.BranchType;
import com.furnistore.tenant.branch.domain.Location;
import com.furnistore.tenant.branch.domain.LocationRepository;
import com.furnistore.tenant.branch.domain.LocationType;
import com.furnistore.tenant.shared.domain.TenantServiceErrorCode;
import com.furnistore.tenant.tenant.application.TenantService;
import com.furnistore.tenant.tenant.application.UsageCounter;
import com.furnistore.tenant.tenant.domain.Country;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Branches (stores, warehouses) and their storage locations. A caller limited to some branches sees
 * and changes only those; a branch outside the caller's scope answers 404, like another tenant's.
 */
@Service
public class BranchService {

    private static final Pattern GST_STATE_CODE = Pattern.compile("^[0-9]{2}$");
    private static final Pattern STATE_CODE = Pattern.compile("^[A-Z0-9-]{1,10}$");

    private final BranchRepository branches;
    private final LocationRepository locations;
    private final TenantService tenants;
    private final ApplicationEventPublisher events;

    public BranchService(BranchRepository branches, LocationRepository locations, TenantService tenants,
                         ApplicationEventPublisher events) {
        this.branches = branches;
        this.locations = locations;
        this.tenants = tenants;
        this.events = events;
    }

    public record BranchView(UUID id, String code, String name, @Nullable String nameAr, BranchType type,
                             String timezone, Address address, boolean active, long version) {

        static BranchView of(Branch branch) {
            return new BranchView(branch.getId(), branch.getCode(), branch.getName(), branch.getNameAr(),
                    branch.getType(), branch.getTimezone(), branch.getAddress(), branch.isActive(), branch.getVersion());
        }
    }

    public record LocationView(UUID id, UUID branchId, String code, String name, LocationType type, boolean active,
                               long version) {

        static LocationView of(Location location) {
            return new LocationView(location.getId(), location.getBranchId(), location.getCode(), location.getName(),
                    location.getType(), location.isActive(), location.getVersion());
        }
    }

    public record BranchCommand(String code, String name, @Nullable String nameAr, BranchType type,
                                @Nullable String timezone, Address address, @Nullable Long version) {
    }

    public record LocationCommand(String code, String name, LocationType type, boolean active, @Nullable Long version) {
    }

    /** Branches the caller may see: all of them, or those in their branch scope. */
    @Transactional(readOnly = true)
    public List<BranchView> list() {
        TenantContext caller = TenantContext.require();
        List<Branch> visible = caller.allBranches()
                ? branches.findAllByOrderByCode()
                : branches.findByIdInOrderByCode(caller.branchIds());
        return visible.stream().map(BranchView::of).toList();
    }

    @Transactional(readOnly = true)
    public List<BranchView> all() {
        return branches.findAllByOrderByCode().stream().map(BranchView::of).toList();
    }

    @Transactional(readOnly = true)
    public BranchView get(UUID id) {
        return BranchView.of(visible(id));
    }

    /** Fails unless every id is an active branch of the current tenant. */
    @Transactional(readOnly = true)
    public void requireActive(Set<UUID> ids) {
        if (ids.isEmpty()) {
            return;
        }
        long active = branches.findByIdInOrderByCode(ids).stream().filter(Branch::isActive).count();
        if (active != ids.size()) {
            throw new DomainException(CommonErrorCode.BUSINESS_RULE_VIOLATION, "Unknown or inactive branch");
        }
    }

    @Transactional
    public BranchView create(BranchCommand command) {
        tenants.reserveCapacityForOneMore(UsageCounter.Resource.BRANCHES);
        Country country = tenants.country();
        String timezone = command.timezone() == null ? country.defaultTimezone() : command.timezone();
        validate(country, timezone, command.address());
        if (branches.findByCode(command.code()).isPresent()) {
            throw new DomainException(TenantServiceErrorCode.DUPLICATE_CODE, "A branch with code " + command.code() + " exists");
        }
        Branch branch = branches.saveAndFlush(new Branch(command.code(), command.name(), command.nameAr(),
                command.type(), timezone, command.address()));
        publish(BranchChanged.Change.CREATED, branch);
        createDefaultLocations(branch);
        return BranchView.of(branch);
    }

    @Transactional
    public BranchView update(UUID id, BranchCommand command) {
        Branch branch = visible(id);
        requireVersion(branch.getVersion(), command.version());
        if (!branch.getCode().equals(command.code())) {
            throw new DomainException(CommonErrorCode.VALIDATION_FAILED, "A branch code cannot be changed");
        }
        String timezone = command.timezone() == null ? branch.getTimezone() : command.timezone();
        validate(tenants.country(), timezone, command.address());
        branch.update(command.name(), command.nameAr(), command.type(), timezone, command.address());
        branches.saveAndFlush(branch);
        publish(BranchChanged.Change.UPDATED, branch);
        return BranchView.of(branch);
    }

    @Transactional
    public BranchView deactivate(UUID id) {
        Branch branch = visible(id);
        if (branch.isActive() && branches.countByActiveTrue() <= 1) {
            throw new DomainException(CommonErrorCode.BUSINESS_RULE_VIOLATION, "The last active branch cannot be deactivated");
        }
        branch.deactivate();
        branches.saveAndFlush(branch);
        publish(BranchChanged.Change.DEACTIVATED, branch);
        return BranchView.of(branch);
    }

    @Transactional
    public BranchView reactivate(UUID id) {
        Branch branch = visible(id);
        if (!branch.isActive()) {
            tenants.reserveCapacityForOneMore(UsageCounter.Resource.BRANCHES);
            branch.reactivate();
            branches.saveAndFlush(branch);
            publish(BranchChanged.Change.REACTIVATED, branch);
        }
        return BranchView.of(branch);
    }

    /** Onboarding: the tenant's first store (no-op if the tenant has branches). */
    @Transactional
    public List<BranchView> createFirstBranch(BranchCommand command) {
        if (branches.count() == 0) {
            create(command);
        }
        return all();
    }

    @Transactional(readOnly = true)
    public List<LocationView> locations(UUID branchId) {
        visible(branchId);
        return locations.findByBranchIdOrderByCode(branchId).stream().map(LocationView::of).toList();
    }

    @Transactional
    public LocationView createLocation(UUID branchId, LocationCommand command) {
        Branch branch = visible(branchId);
        if (!branch.isActive()) {
            throw new DomainException(CommonErrorCode.BUSINESS_RULE_VIOLATION, "The branch is inactive");
        }
        if (locations.existsByBranchIdAndCode(branchId, command.code())) {
            throw new DomainException(TenantServiceErrorCode.DUPLICATE_CODE,
                    "A location with code " + command.code() + " exists in this branch");
        }
        Location location = locations.saveAndFlush(new Location(branchId, command.code(), command.name(), command.type()));
        publish(LocationChanged.Change.CREATED, location);
        return LocationView.of(location);
    }

    @Transactional
    public LocationView updateLocation(UUID branchId, UUID locationId, LocationCommand command) {
        visible(branchId);
        Location location = locations.findByIdAndBranchId(locationId, branchId)
                .orElseThrow(() -> new ResourceNotFoundException("Location"));
        requireVersion(location.getVersion(), command.version());
        if (!location.getCode().equals(command.code())) {
            throw new DomainException(CommonErrorCode.VALIDATION_FAILED, "A location code cannot be changed");
        }
        location.update(command.name(), command.type(), command.active());
        locations.saveAndFlush(location);
        publish(LocationChanged.Change.UPDATED, location);
        return LocationView.of(location);
    }

    private void createDefaultLocations(Branch branch) {
        if (branch.getType() == BranchType.STORE) {
            publish(LocationChanged.Change.CREATED, locations.save(new Location(branch.getId(), "SHOWROOM", "Showroom floor", LocationType.SHOWROOM)));
        }
        publish(LocationChanged.Change.CREATED, locations.save(new Location(branch.getId(), "STOCK", "Stock room", LocationType.STOCKROOM)));
        locations.flush();
    }

    private Branch visible(UUID id) {
        Branch branch = branches.findById(id).orElseThrow(() -> new ResourceNotFoundException("Branch"));
        if (!TenantContext.require().coversBranch(branch.getId())) {
            throw new ResourceNotFoundException("Branch");
        }
        return branch;
    }

    private static void requireVersion(long current, @Nullable Long expected) {
        if (expected != null && expected != current) {
            throw new DomainException(CommonErrorCode.CONCURRENT_MODIFICATION,
                    "Someone else changed this record. Reload it and try again.");
        }
    }

    static void validate(Country country, String timezone, Address address) {
        try {
            ZoneId.of(timezone);
        } catch (DateTimeException e) {
            throw new DomainException(CommonErrorCode.VALIDATION_FAILED, "Unknown time zone " + timezone);
        }
        String stateCode = address.stateCode();
        if (country.requiresStateCode() && (stateCode == null || !GST_STATE_CODE.matcher(stateCode).matches())) {
            throw new DomainException(CommonErrorCode.VALIDATION_FAILED,
                    "Branches in India need the two-digit GST state code (e.g. 29 for Karnataka)");
        }
        if (stateCode != null && !STATE_CODE.matcher(stateCode).matches()) {
            throw new DomainException(CommonErrorCode.VALIDATION_FAILED, "Invalid state code");
        }
    }

    private void publish(BranchChanged.Change change, Branch branch) {
        events.publishEvent(BranchChanged.now(change, TenantContext.require().tenantId(), branch.getId(),
                branch.getCode(), branch.getName(), branch.getNameAr(), branch.getType().name(), branch.getTimezone(),
                branch.getAddress().stateCode(), branch.isActive()));
    }

    private void publish(LocationChanged.Change change, Location location) {
        events.publishEvent(LocationChanged.now(change, TenantContext.require().tenantId(), location.getId(),
                location.getBranchId(), location.getCode(), location.getName(), location.getType().name(),
                location.isActive()));
    }
}
