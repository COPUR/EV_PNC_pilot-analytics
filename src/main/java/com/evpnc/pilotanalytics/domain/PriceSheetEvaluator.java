package com.evpnc.pilotanalytics.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Evaluates guest pricing and K8 direct-card variance bands under ADR-0006.
 */
public final class PriceSheetEvaluator {

    private static final double MAX_MARGIN = 0.20;
    private static final double DIRECT_CARD_BAND = 0.15;

    private PriceSheetEvaluator() {
    }

    /**
     * Raised when pricing configuration violates ADR-0006 margin/reference constraints.
     */
    public static final class PricingPolicyException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        public PricingPolicyException(String message) {
            super(message);
        }
    }

    /**
     * Tariff parameters for one EVSE/channel pair.
     */
    public record TariffInput(
        String evseUid,
        String channel,
        double b2bEnergyTlKwh,
        double nonEnergyComponentsTl,
        double referenceSessionKwh,
        double margin,
        double vat,
        Double directCardPriceTlKwh
    ) {
    }

    /**
     * Computes ADR-0006 guest price per kWh (rounded to 4 decimal places):
     * {@code (b2bEnergy + nonEnergy / referenceKwh) * (1 + margin) * (1 + vat)}.
     *
     * @param input tariff parameters
     * @return computed guest TL/kWh price
     */
    public static double computeGuestPrice(TariffInput input) {
        if (input.margin() < 0.0 || input.margin() > MAX_MARGIN) {
            throw new PricingPolicyException("ADR-0006 violation: margin must be between 0.0 and 0.20");
        }
        if (input.referenceSessionKwh() <= 0.0) {
            throw new PricingPolicyException("referenceSessionKwh must be positive");
        }
        double perKwhCost = input.b2bEnergyTlKwh() + (input.nonEnergyComponentsTl() / input.referenceSessionKwh());
        double raw = perKwhCost * (1.0 + input.margin()) * (1.0 + input.vat());
        return BigDecimal.valueOf(raw).setScale(4, RoundingMode.HALF_UP).doubleValue();
    }

    /**
     * Evaluates a batch of tariffs against the 15% direct-card band and K8 <= 15% average premium gate.
     *
     * @param inputs list of tariffs
     * @return structured price sheet summary map
     */
    public static Map<String, Object> evaluatePriceSheet(List<TariffInput> inputs) {
        List<String> flagged = new ArrayList<>();
        List<Double> diffs = new ArrayList<>();
        for (TariffInput t : inputs) {
            double guestPrice = computeGuestPrice(t);
            if (t.directCardPriceTlKwh() != null && t.directCardPriceTlKwh() > 0.0) {
                double relDiff = (guestPrice - t.directCardPriceTlKwh()) / t.directCardPriceTlKwh();
                diffs.add(relDiff);
                if (relDiff > DIRECT_CARD_BAND) {
                    flagged.add(t.evseUid());
                }
            }
        }
        double avgDiff = diffs.stream().mapToDouble(Double::doubleValue).average().orElse(0.0);
        boolean passesK8 = avgDiff <= DIRECT_CARD_BAND;
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("flagged_evses", flagged);
        out.put("flagged_count", flagged.size());
        double roundedAvg = BigDecimal.valueOf(avgDiff).setScale(4, RoundingMode.HALF_UP).doubleValue();
        out.put("average_direct_card_premium", roundedAvg);
        out.put("passes_k8_average", passesK8);
        return out;
    }
}
