package com.furnistore.catalog.category.domain;

import com.furnistore.catalog.shared.domain.CatalogErrorCode;
import com.furnistore.catalog.shared.domain.Json;
import com.furnistore.commons.core.error.CommonErrorCode;
import com.furnistore.commons.core.error.DomainException;
import com.furnistore.commons.data.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import org.hibernate.annotations.ColumnTransformer;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * An attribute the tenant defines once and attaches to categories, e.g. "material" (ENUM, product
 * level) or "fabric" (ENUM, variant option). Code, type and level are fixed once created.
 */
@Entity
@Table(name = "attribute_definition")
public class AttributeDefinition extends TenantScopedEntity {

    public static final int MAX_TEXT = 200;
    private static final Pattern VALUE_CODE = Pattern.compile("^[A-Z0-9][A-Z0-9_]{0,39}$");
    private static final Set<String> DIMENSION_KEYS = Set.of("length", "width", "height");
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    @Column(nullable = false, updatable = false)
    private String code;

    @Column(name = "name_en", nullable = false)
    private String nameEn;

    @Column(name = "name_ar")
    private @Nullable String nameAr;

    @Enumerated(EnumType.STRING)
    @Column(name = "data_type", nullable = false, updatable = false)
    private AttributeDataType dataType;

    @Column
    private @Nullable String unit;

    @Column(name = "allowed_values", nullable = false, columnDefinition = "jsonb")
    @ColumnTransformer(write = "cast(? as jsonb)")
    private String allowedValues;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private AttributeLevel level;

    @Column(nullable = false)
    private boolean active;

    protected AttributeDefinition() {
    }

    public AttributeDefinition(String code, String nameEn, @Nullable String nameAr, AttributeDataType dataType,
                               AttributeLevel level, @Nullable String unit, List<AllowedValue> allowedValues) {
        this.code = code;
        this.dataType = dataType;
        this.level = level;
        this.active = true;
        apply(nameEn, nameAr, unit, allowedValues);
    }

    /** Names, unit and choices may change; code, type and level may not. */
    public void update(String newNameEn, @Nullable String newNameAr, @Nullable String newUnit, List<AllowedValue> values) {
        apply(newNameEn, newNameAr, newUnit, values);
    }

    private void apply(String newNameEn, @Nullable String newNameAr, @Nullable String newUnit, List<AllowedValue> values) {
        if (dataType == AttributeDataType.ENUM) {
            if (values.isEmpty()) {
                throw invalidDefinition("An ENUM attribute needs at least one allowed value");
            }
            Set<String> seen = new HashSet<>();
            for (AllowedValue value : values) {
                if (!VALUE_CODE.matcher(value.value()).matches()) {
                    throw invalidDefinition("Allowed value codes are upper case letters, digits and _ (e.g. LIGHT_GREY)");
                }
                if (!seen.add(value.value())) {
                    throw invalidDefinition("Allowed value " + value.value() + " is listed twice");
                }
            }
        } else if (!values.isEmpty()) {
            throw invalidDefinition("Only ENUM attributes have allowed values");
        }
        if (newUnit != null && dataType != AttributeDataType.NUMBER && dataType != AttributeDataType.DIMENSIONS) {
            throw invalidDefinition("Only NUMBER and DIMENSIONS attributes have a unit");
        }
        this.nameEn = newNameEn;
        this.nameAr = newNameAr;
        this.unit = newUnit;
        this.allowedValues = Json.write(values);
    }

    public void deactivate() {
        this.active = false;
    }

    public void reactivate() {
        this.active = true;
    }

    /**
     * The value in its stored form, or 422 {@code INVALID_ATTRIBUTE} if it does not fit the definition:
     * TEXT trimmed (1..200 characters), NUMBER any JSON number, BOOLEAN true/false, ENUM one of the
     * allowed codes (case ignored), DIMENSIONS an object of positive length, width and height.
     */
    public JsonNode normalize(JsonNode value) {
        return switch (dataType) {
            case TEXT -> {
                String text = value.isString() ? value.asString().strip() : "";
                if (text.isEmpty() || text.length() > MAX_TEXT) {
                    throw invalidValue("text of 1 to " + MAX_TEXT + " characters");
                }
                yield NODES.stringNode(text);
            }
            case NUMBER -> {
                if (!value.isNumber()) {
                    throw invalidValue("a number");
                }
                yield NODES.numberNode(plain(value.decimalValue()));
            }
            case BOOLEAN -> {
                if (!value.isBoolean()) {
                    throw invalidValue("true or false");
                }
                yield value;
            }
            case ENUM -> {
                String code = value.isString() ? value.asString().strip().toUpperCase(Locale.ROOT) : "";
                if (getAllowedValues().stream().noneMatch(allowed -> allowed.value().equals(code))) {
                    throw invalidValue("one of " + getAllowedValues().stream().map(AllowedValue::value).toList());
                }
                yield NODES.stringNode(code);
            }
            case DIMENSIONS -> {
                if (!value.isObject() || !DIMENSION_KEYS.equals(new HashSet<>(value.propertyNames()))) {
                    throw invalidValue("{\"length\": …, \"width\": …, \"height\": …}");
                }
                ObjectNode dimensions = NODES.objectNode();
                for (String key : Arrays.asList("length", "width", "height")) {
                    JsonNode side = value.get(key);
                    if (!side.isNumber() || side.decimalValue().compareTo(BigDecimal.ZERO) <= 0) {
                        throw invalidValue("positive numbers for length, width and height");
                    }
                    dimensions.put(key, plain(side.decimalValue()));
                }
                yield dimensions;
            }
        };
    }

    /** A stored value as people read it, e.g. "Grey velvet" for an ENUM code, "280 × 180 × 85 cm". */
    public String label(JsonNode value, boolean arabic) {
        return switch (dataType) {
            case ENUM -> getAllowedValues().stream().filter(allowed -> allowed.value().equals(value.asString()))
                    .findFirst()
                    .map(allowed -> arabic && allowed.labelAr() != null ? allowed.labelAr() : allowed.labelEn())
                    .orElse(value.asString());
            case DIMENSIONS -> value.get("length").decimalValue().toPlainString() + " × "
                    + value.get("width").decimalValue().toPlainString() + " × "
                    + value.get("height").decimalValue().toPlainString() + (unit == null ? "" : " " + unit);
            case NUMBER -> value.decimalValue().toPlainString() + (unit == null ? "" : " " + unit);
            case BOOLEAN -> value.asBoolean() ? (arabic ? "نعم" : "Yes") : (arabic ? "لا" : "No");
            case TEXT -> value.asString();
        };
    }

    /** Without trailing zeros and never in exponent form (220, not 2.2E+2), so equal numbers are stored alike. */
    private static BigDecimal plain(BigDecimal number) {
        BigDecimal stripped = number.stripTrailingZeros();
        return stripped.scale() < 0 ? stripped.setScale(0) : stripped;
    }

    private DomainException invalidValue(String expected) {
        return new DomainException(CatalogErrorCode.INVALID_ATTRIBUTE, "Attribute " + code + " must be " + expected);
    }

    private static DomainException invalidDefinition(String detail) {
        return new DomainException(CommonErrorCode.VALIDATION_FAILED, detail);
    }

    public String getCode() {
        return code;
    }

    public String getNameEn() {
        return nameEn;
    }

    public @Nullable String getNameAr() {
        return nameAr;
    }

    public AttributeDataType getDataType() {
        return dataType;
    }

    public @Nullable String getUnit() {
        return unit;
    }

    public List<AllowedValue> getAllowedValues() {
        return Arrays.asList(Json.convert(Json.read(allowedValues), AllowedValue[].class));
    }

    public AttributeLevel getLevel() {
        return level;
    }

    public boolean isActive() {
        return active;
    }
}
