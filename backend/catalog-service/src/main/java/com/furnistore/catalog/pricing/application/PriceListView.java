package com.furnistore.catalog.pricing.application;

import com.furnistore.catalog.pricing.domain.PriceList;
import org.jspecify.annotations.Nullable;

import java.util.Currency;
import java.util.UUID;

public record PriceListView(UUID id, String code, String nameEn, @Nullable String nameAr, Currency currency,
                            boolean defaultList, boolean active, long version) {

    static PriceListView of(PriceList list) {
        return new PriceListView(list.getId(), list.getCode(), list.getNameEn(), list.getNameAr(), list.getCurrency(),
                list.isDefaultList(), list.isActive(), list.getVersion());
    }
}
