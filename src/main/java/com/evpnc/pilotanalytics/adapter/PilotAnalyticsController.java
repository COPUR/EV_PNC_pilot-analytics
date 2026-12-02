package com.evpnc.pilotanalytics.adapter;

import com.evpnc.pilotanalytics.domain.DashboardBuilder;
import com.evpnc.pilotanalytics.domain.K1CountEngine.K1InputException;
import com.evpnc.pilotanalytics.domain.KpiEngine;
import com.evpnc.pilotanalytics.domain.PriceSheetEvaluator;
import com.evpnc.pilotanalytics.domain.PriceSheetEvaluator.PricingPolicyException;
import com.evpnc.pilotanalytics.domain.PriceSheetEvaluator.TariffInput;
import com.evpnc.pilotanalytics.domain.PrivacyGuard.PrivacyViolationException;
import java.net.URI;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * REST adapter exposing pilot analytics computations with RFC 9457 ProblemDetail error responses.
 */
@RestController
@RequestMapping("/api/v1/pilot")
public class PilotAnalyticsController {

    /**
     * Request payload for KPI evaluation.
     */
    public record KpiRequest(
        List<Map<String, Object>> sessions,
        List<Map<String, Object>> trips,
        List<Map<String, Object>> pncAttempts,
        List<Map<String, Object>> guestOffers,
        List<Map<String, Object>> powerSharingSamples,
        List<Map<String, Object>> coverageRecords
    ) {
    }

    /**
     * Request payload for dashboard synthesis.
     */
    public record DashboardRequest(
        String asOf,
        Map<String, Object> k1Report,
        Map<String, Object> kpis,
        Map<String, Object> priceSheet
    ) {
    }

    /**
     * Computes KPI-1..KPI-7 after strict PII/GPS enforcement.
     *
     * @param req KPI input slices
     * @return computed KPI report
     */
    @PostMapping("/kpis")
    public Map<String, Object> evaluateKpis(@RequestBody KpiRequest req) {
        return KpiEngine.computeKpis(
            req.sessions() == null ? List.of() : req.sessions(),
            req.trips() == null ? List.of() : req.trips(),
            req.pncAttempts() == null ? List.of() : req.pncAttempts(),
            req.guestOffers() == null ? List.of() : req.guestOffers(),
            req.powerSharingSamples() == null ? List.of() : req.powerSharingSamples(),
            req.coverageRecords() == null ? List.of() : req.coverageRecords()
        );
    }

    /**
     * Evaluates guest pricing and K8 band compliance under ADR-0006.
     *
     * @param tariffs input tariffs
     * @return price sheet evaluation summary
     */
    @PostMapping("/price-sheet")
    public Map<String, Object> evaluatePriceSheet(@RequestBody List<TariffInput> tariffs) {
        return PriceSheetEvaluator.evaluatePriceSheet(tariffs);
    }

    /**
     * Builds the GO/HOLD corridor pilot dashboard payload.
     *
     * @param req dashboard components
     * @return synthesized dashboard map
     */
    @PostMapping("/dashboard")
    public Map<String, Object> buildDashboard(@RequestBody DashboardRequest req) {
        return DashboardBuilder.buildDashboard(
            req.asOf(), req.k1Report(), req.kpis(), req.priceSheet()
        );
    }

    /**
     * RFC 9457 exception translator for domain privacy, pricing, and CSV input errors.
     */
    @RestControllerAdvice
    public static final class DomainExceptionHandler {

        @ExceptionHandler({PrivacyViolationException.class, PricingPolicyException.class, K1InputException.class})
        public ProblemDetail handleDomainViolation(RuntimeException ex) {
            ProblemDetail pd = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, ex.getMessage());
            pd.setTitle("Domain Guardrail Violation");
            pd.setType(URI.create("https://evpnc.example/problems/domain-guardrail-violation"));
            return pd;
        }
    }
}
