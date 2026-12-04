package eu.hansolo.duckinsurance.service;

import eu.hansolo.duckinsurance.audit.Audited;
import eu.hansolo.duckinsurance.domain.Customer;
import eu.hansolo.duckinsurance.domain.DomainException;
import eu.hansolo.duckinsurance.domain.Duck;
import eu.hansolo.duckinsurance.domain.Policy;
import eu.hansolo.duckinsurance.domain.PolicyStatus;
import eu.hansolo.duckinsurance.domain.PolicyType;
import eu.hansolo.duckinsurance.repo.Policies;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.security.enterprise.SecurityContext;
import jakarta.transaction.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

@ApplicationScoped
@Transactional
public class PolicyService {

    @Inject
    private Policies          policies;
    @Inject
    private DuckService       ducks;
    @Inject
    private CustomerService   customers;
    @Inject
    private PremiumCalculator calculator;
    @Inject
    private SecurityContext   securityContext;


    public List<Policy> list() {
        try (Stream<Policy> all = policies.findAll()) { return all.sorted(Comparator.comparing(Policy::getId)).toList(); }
    }

    public Policy get(long id) {
        return policies.findById(id).orElseThrow(() -> DomainException.notFound("Policy " + id));
    }

    public List<Policy> forCustomer(long customerId) {
        return policies.byCustomer(customerId);
    }

    public BigDecimal quote(long duckId, PolicyType type, BigDecimal coverage) {
        return calculator.annualPremium(type, coverage, ducks.get(duckId));
    }

    /**
     * Issues a policy. Only admins may do this, whichever way the call comes in: the Policies page, the REST API or the MCP tool issue_policy.
     * The check is here and not only in @RolesAllowed on the REST resource, because the MCP tool calls this service directly.
     */
    @Audited
    public Policy issue(long duckId, PolicyType type, BigDecimal coverage, LocalDate start) {
        requireAdmin("issue policies");
        return create(duckId, type, coverage, start);
    }

    /** For the DataSeeder only: it runs at startup without a logged-in caller, so it cannot pass the admin check. */
    @Audited
    public Policy issueForSeeding(long duckId, PolicyType type, BigDecimal coverage, LocalDate start) {
        return create(duckId, type, coverage, start);
    }

    /** Refuses callers who are not admins, before anything is read or written. Also called by the MCP tool before it asks the user to confirm. */
    public void requireAdmin(String what) {
        if (!securityContext.isCallerInRole("ADMIN")) throw DomainException.forbidden("Only admins can " + what);
    }

    private Policy create(long duckId, PolicyType type, BigDecimal coverage, LocalDate start) {
        Duck duck = ducks.get(duckId);
        Customer owner = customers.get(duck.getOwnerId());
        if (owner.getAge() < 18) throw DomainException.conflict("Owners under 18 cannot hold a policy. Please ask a grown-up duck owner");
        Policy policy = new Policy();
        policy.setCustomerId(owner.getId());
        policy.setDuckId(duckId);
        policy.setType(type);
        policy.setCoverageAmount(coverage);
        policy.setAnnualPremium(calculator.annualPremium(type, coverage, duck));
        policy.setStartDate(start);
        policy.setEndDate(start.plusYears(1));
        policy.setStatus(PolicyStatus.ACTIVE);
        return policies.save(policy);
    }

    @Audited
    public Policy cancel(long id) {
        requireAdmin("cancel policies");
        Policy policy = get(id);
        if (policy.getStatus() != PolicyStatus.ACTIVE) throw DomainException.conflict("Only active policies can be cancelled");
        policy.setStatus(PolicyStatus.CANCELLED);
        return policies.save(policy);
    }

    /** Called by the scheduled job. */
    public int expireOverdue() {
        List<Policy> overdue = policies.byStatus(PolicyStatus.ACTIVE).stream().filter(p -> p.getEndDate().isBefore(LocalDate.now())).toList();
        overdue.forEach(p -> { p.setStatus(PolicyStatus.EXPIRED); policies.save(p); });
        return overdue.size();
    }
}
