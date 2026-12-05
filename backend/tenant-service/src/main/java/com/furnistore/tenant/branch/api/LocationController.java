package com.furnistore.tenant.branch.api;

import com.furnistore.commons.web.openapi.ApiAudience;
import com.furnistore.tenant.branch.application.BranchService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Storage locations inside a branch. */
@RestController
@RequestMapping("/api/v1/branches/{branchId}/locations")
@Tag(name = "Locations", description = "Storage locations (showroom, stock room, bins, repair, in transit) of a branch")
@ApiAudience(ApiAudience.Audience.ADMIN)
class LocationController {

    private final BranchService branches;

    LocationController(BranchService branches) {
        this.branches = branches;
    }

    @GetMapping
    @PreAuthorize("@authz.member()")
    @Operation(summary = "List a branch's locations")
    @ApiResponse(responseCode = "200", description = "Locations ordered by code")
    @ApiResponse(responseCode = "404", description = "No such branch, or outside the caller's branch scope")
    List<BranchDtos.LocationResponse> list(@PathVariable UUID branchId) {
        return branches.locations(branchId).stream().map(BranchDtos.LocationResponse::of).toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("@authz.canInBranch('branch:manage', #branchId)")
    @Operation(summary = "Create a location")
    @ApiResponse(responseCode = "201", description = "Location created")
    @ApiResponse(responseCode = "409", description = "Code already used in this branch (DUPLICATE_CODE)")
    BranchDtos.LocationResponse create(@PathVariable UUID branchId, @Valid @RequestBody BranchDtos.LocationRequest request) {
        return BranchDtos.LocationResponse.of(branches.createLocation(branchId, request.toCommand()));
    }

    @PutMapping("/{locationId}")
    @PreAuthorize("@authz.canInBranch('branch:manage', #branchId)")
    @Operation(summary = "Update a location", description = "Rename, change type, (de)activate. Send the version you read.")
    @ApiResponse(responseCode = "200", description = "Location updated")
    BranchDtos.LocationResponse update(@PathVariable UUID branchId, @PathVariable UUID locationId,
                                       @Valid @RequestBody BranchDtos.LocationRequest request) {
        return BranchDtos.LocationResponse.of(branches.updateLocation(branchId, locationId, request.toCommand()));
    }
}
