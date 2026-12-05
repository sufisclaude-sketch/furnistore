package com.furnistore.tenant.branch.api;

import com.furnistore.tenant.branch.application.BranchService;
import com.furnistore.tenant.branch.domain.Address;
import com.furnistore.tenant.branch.domain.BranchType;
import com.furnistore.tenant.branch.domain.LocationType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

import java.util.UUID;

/** Request and response bodies of the branch and location endpoints. */
final class BranchDtos {

    private BranchDtos() {
    }

    @Schema(name = "Address")
    record AddressDto(
            @Schema(example = "King Fahd Road, Al Olaya", nullable = true) @Nullable @Size(max = 120) String line1,
            @Schema(example = "Building 12", nullable = true) @Nullable @Size(max = 120) String line2,
            @Schema(example = "Riyadh", nullable = true) @Nullable @Size(max = 80) String city,
            @Schema(description = "Region; in India the two-digit GST state code (required there)", example = "29",
                    nullable = true) @Nullable @Pattern(regexp = "^[A-Z0-9-]{1,10}$") String stateCode,
            @Schema(example = "12214", nullable = true) @Nullable @Size(max = 12) String postalCode) {

        Address toAddress() {
            return new Address(line1, line2, city, stateCode, postalCode);
        }

        static AddressDto of(Address address) {
            return new AddressDto(address.line1(), address.line2(), address.city(), address.stateCode(), address.postalCode());
        }
    }

    @Schema(name = "BranchRequest", description = "A store or warehouse")
    record BranchRequest(
            @Schema(description = "Short code, unique in the tenant, fixed once created", example = "RYD-01")
            @NotBlank @Pattern(regexp = "^[A-Z0-9][A-Z0-9-]{0,19}$") String code,
            @Schema(example = "Riyadh Showroom") @NotBlank @Size(max = 100) String name,
            @Schema(example = "معرض الرياض", nullable = true) @Nullable @Size(max = 100) String nameAr,
            @Schema(example = "STORE") @NotNull BranchType type,
            @Schema(description = "IANA time zone; defaults to the country's", example = "Asia/Riyadh", nullable = true)
            @Nullable @Size(max = 60) String timezone,
            @Valid @Nullable AddressDto address,
            @Schema(description = "On update: the version you read", example = "0", nullable = true)
            @Nullable @PositiveOrZero Long version) {

        BranchService.BranchCommand toCommand() {
            return new BranchService.BranchCommand(code, name, nameAr, type, timezone,
                    address == null ? Address.EMPTY : address.toAddress(), version);
        }
    }

    @Schema(name = "Branch")
    record BranchResponse(
            @Schema(example = "0193a0c0-0000-7000-8000-0000000000b1") UUID id,
            @Schema(example = "RYD-01") String code,
            @Schema(example = "Riyadh Showroom") String name,
            @Schema(example = "معرض الرياض", nullable = true) @Nullable String nameAr,
            @Schema(example = "STORE") BranchType type,
            @Schema(example = "Asia/Riyadh") String timezone,
            AddressDto address,
            @Schema(example = "true") boolean active,
            @Schema(example = "0") long version) {

        static BranchResponse of(BranchService.BranchView branch) {
            return new BranchResponse(branch.id(), branch.code(), branch.name(), branch.nameAr(), branch.type(),
                    branch.timezone(), AddressDto.of(branch.address()), branch.active(), branch.version());
        }
    }

    @Schema(name = "LocationRequest", description = "A storage location inside a branch")
    record LocationRequest(
            @Schema(description = "Unique in the branch, fixed once created", example = "BIN-A1")
            @NotBlank @Pattern(regexp = "^[A-Z0-9][A-Z0-9-]{0,19}$") String code,
            @Schema(example = "Aisle A, bin 1") @NotBlank @Size(max = 100) String name,
            @Schema(example = "BIN") @NotNull LocationType type,
            @Schema(example = "true", defaultValue = "true") @Nullable Boolean active,
            @Schema(description = "On update: the version you read", example = "0", nullable = true)
            @Nullable @PositiveOrZero Long version) {

        BranchService.LocationCommand toCommand() {
            return new BranchService.LocationCommand(code, name, type, active == null || active, version);
        }
    }

    @Schema(name = "Location")
    record LocationResponse(
            @Schema(example = "0193a0c0-0000-7000-8000-0000000000c1") UUID id,
            @Schema(example = "0193a0c0-0000-7000-8000-0000000000b1") UUID branchId,
            @Schema(example = "BIN-A1") String code,
            @Schema(example = "Aisle A, bin 1") String name,
            @Schema(example = "BIN") LocationType type,
            @Schema(example = "true") boolean active,
            @Schema(example = "0") long version) {

        static LocationResponse of(BranchService.LocationView location) {
            return new LocationResponse(location.id(), location.branchId(), location.code(), location.name(),
                    location.type(), location.active(), location.version());
        }
    }
}
