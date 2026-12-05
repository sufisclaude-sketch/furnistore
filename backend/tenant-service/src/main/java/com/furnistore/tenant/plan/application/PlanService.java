package com.furnistore.tenant.plan.application;

import com.furnistore.commons.core.error.ResourceNotFoundException;
import com.furnistore.commons.core.error.DomainException;
import com.furnistore.tenant.plan.domain.Plan;
import com.furnistore.tenant.plan.domain.PlanLimits;
import com.furnistore.tenant.plan.domain.PlanRepository;
import com.furnistore.tenant.shared.domain.TenantServiceErrorCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/** Subscription plans (platform administration). */
@Service
public class PlanService {

    private final PlanRepository plans;

    public PlanService(PlanRepository plans) {
        this.plans = plans;
    }

    public record PlanView(UUID id, String code, String name, PlanLimits limits, boolean active, long version) {

        static PlanView of(Plan plan) {
            return new PlanView(plan.getId(), plan.getCode(), plan.getName(), plan.limits(), plan.isActive(),
                    plan.getVersion());
        }
    }

    @Transactional(readOnly = true)
    public List<PlanView> list() {
        return plans.findAllByOrderByCode().stream().map(PlanView::of).toList();
    }

    @Transactional(readOnly = true)
    public PlanView get(String code) {
        return PlanView.of(require(code));
    }

    @Transactional(readOnly = true)
    public PlanView get(UUID id) {
        return plans.findById(id).map(PlanView::of).orElseThrow(() -> new ResourceNotFoundException("Plan"));
    }

    @Transactional
    public PlanView create(String code, String name, PlanLimits limits) {
        if (plans.findByCode(code).isPresent()) {
            throw new DomainException(TenantServiceErrorCode.DUPLICATE_CODE, "A plan with code " + code + " exists");
        }
        return PlanView.of(plans.save(new Plan(code, name, limits)));
    }

    @Transactional
    public PlanView update(String code, String name, PlanLimits limits, boolean active) {
        Plan plan = require(code);
        plan.update(name, limits, active);
        return PlanView.of(plans.saveAndFlush(plan));
    }

    private Plan require(String code) {
        return plans.findByCode(code).orElseThrow(() -> new ResourceNotFoundException("Plan"));
    }
}
