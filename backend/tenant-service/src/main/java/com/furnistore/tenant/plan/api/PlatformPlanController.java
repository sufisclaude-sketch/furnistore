package com.furnistore.tenant.plan.api;

import com.furnistore.commons.core.error.CommonErrorCode;
import com.furnistore.commons.core.error.DomainException;
import com.furnistore.commons.web.openapi.ApiAudience;
import com.furnistore.tenant.plan.application.PlanService;
import com.furnistore.tenant.plan.domain.PlanLimits;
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

/** Subscription plans. SaaS owner only (PLATFORM_SUPER_ADMIN with MFA). */
@RestController
@RequestMapping("/api/v1/platform/plans")
@Tag(name = "Platform: plans", description = "Subscription plans and their limits (SaaS owner only)")
@ApiAudience(ApiAudience.Audience.PLATFORM)
class PlatformPlanController {

    private final PlanService plans;

    PlatformPlanController(PlanService plans) {
        this.plans = plans;
    }

    @GetMapping
    @PreAuthorize("@authz.can('platform:plan:manage')")
    @Operation(summary = "List plans")
    @ApiResponse(responseCode = "200", description = "All plans, active or not")
    List<PlanDtos.PlanResponse> list() {
        return plans.list().stream().map(PlanDtos.PlanResponse::of).toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("@authz.can('platform:plan:manage')")
    @Operation(summary = "Create a plan")
    @ApiResponse(responseCode = "201", description = "Plan created")
    @ApiResponse(responseCode = "409", description = "Code already used (DUPLICATE_CODE)")
    PlanDtos.PlanResponse create(@Valid @RequestBody PlanDtos.PlanRequest request) {
        return PlanDtos.PlanResponse.of(plans.create(request.code(), request.name(), limits(request)));
    }

    @PutMapping("/{code}")
    @PreAuthorize("@authz.can('platform:plan:manage')")
    @Operation(summary = "Update a plan", description = "Changes name, limits and availability. Existing tenants keep "
            + "the plan; lower limits apply to new branches and users only.")
    @ApiResponse(responseCode = "200", description = "Plan updated")
    @ApiResponse(responseCode = "404", description = "No such plan")
    PlanDtos.PlanResponse update(@PathVariable String code, @Valid @RequestBody PlanDtos.PlanRequest request) {
        if (!code.equals(request.code())) {
            throw new DomainException(CommonErrorCode.VALIDATION_FAILED, "The plan code cannot be changed");
        }
        return PlanDtos.PlanResponse.of(plans.update(code, request.name(), limits(request),
                request.active() == null || request.active()));
    }

    private static PlanLimits limits(PlanDtos.PlanRequest request) {
        return new PlanLimits(request.maxBranches(), request.maxUsers(), request.maxSkus());
    }
}
