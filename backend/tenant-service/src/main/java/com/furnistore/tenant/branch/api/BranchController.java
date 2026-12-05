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

/** Stores and warehouses. Branch-limited users see and manage only their branches. */
@RestController
@RequestMapping("/api/v1/branches")
@Tag(name = "Branches", description = "Stores and warehouses of the tenant")
@ApiAudience(ApiAudience.Audience.ADMIN)
class BranchController {

    private final BranchService branches;

    BranchController(BranchService branches) {
        this.branches = branches;
    }

    @GetMapping
    @PreAuthorize("@authz.member()")
    @Operation(summary = "List branches", description = "All branches, or only the caller's branches if their roles are branch-limited.")
    @ApiResponse(responseCode = "200", description = "Branches ordered by code")
    List<BranchDtos.BranchResponse> list() {
        return branches.list().stream().map(BranchDtos.BranchResponse::of).toList();
    }

    @GetMapping("/{branchId}")
    @PreAuthorize("@authz.member()")
    @Operation(summary = "Get a branch")
    @ApiResponse(responseCode = "200", description = "The branch")
    @ApiResponse(responseCode = "404", description = "No such branch, or outside the caller's branch scope")
    BranchDtos.BranchResponse get(@PathVariable UUID branchId) {
        return BranchDtos.BranchResponse.of(branches.get(branchId));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("@authz.canInAllBranches('branch:manage')")
    @Operation(summary = "Create a branch", description = "Counts against the plan's branch limit. A store gets a "
            + "showroom and a stock room location, a warehouse a stock room. Needs MFA and a tenant-wide role.")
    @ApiResponse(responseCode = "201", description = "Branch created")
    @ApiResponse(responseCode = "409", description = "Code in use (DUPLICATE_CODE) or plan limit reached (PLAN_LIMIT_REACHED)")
    BranchDtos.BranchResponse create(@Valid @RequestBody BranchDtos.BranchRequest request) {
        return BranchDtos.BranchResponse.of(branches.create(request.toCommand()));
    }

    @PutMapping("/{branchId}")
    @PreAuthorize("@authz.canInBranch('branch:manage', #branchId)")
    @Operation(summary = "Update a branch", description = "Send the version you read. The code cannot change.")
    @ApiResponse(responseCode = "200", description = "Branch updated")
    @ApiResponse(responseCode = "409", description = "Changed by someone else (CONCURRENT_MODIFICATION)")
    BranchDtos.BranchResponse update(@PathVariable UUID branchId, @Valid @RequestBody BranchDtos.BranchRequest request) {
        return BranchDtos.BranchResponse.of(branches.update(branchId, request.toCommand()));
    }

    @PostMapping("/{branchId}/deactivate")
    @PreAuthorize("@authz.canInBranch('branch:manage', #branchId)")
    @Operation(summary = "Deactivate a branch", description = "Kept for history; the last active branch cannot be deactivated.")
    @ApiResponse(responseCode = "200", description = "Branch deactivated")
    BranchDtos.BranchResponse deactivate(@PathVariable UUID branchId) {
        return BranchDtos.BranchResponse.of(branches.deactivate(branchId));
    }

    @PostMapping("/{branchId}/reactivate")
    @PreAuthorize("@authz.canInBranch('branch:manage', #branchId)")
    @Operation(summary = "Reactivate a branch", description = "Counts against the plan's branch limit again.")
    @ApiResponse(responseCode = "200", description = "Branch active")
    BranchDtos.BranchResponse reactivate(@PathVariable UUID branchId) {
        return BranchDtos.BranchResponse.of(branches.reactivate(branchId));
    }
}
