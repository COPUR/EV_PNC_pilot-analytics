package com.evpnc.pilotanalytics.adapter;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Spring Boot 4.1.2 entrypoint for EV PnC pilot analytics (Hexagonal/DDD).
 */
@SpringBootApplication
public class PilotAnalyticsApplication {

    /**
     * Boots the HTTP service or executes {@code --k1-cli} batch evaluation when requested.
     *
     * @param args application arguments
     */
    public static void main(String[] args) {
        if (K1ReportService.isCliInvocation(args)) {
            int code = K1ReportService.runCli(args, System.err);
            if (code != 0) {
                System.exit(code);
            }
            return;
        }
        SpringApplication.run(PilotAnalyticsApplication.class, args);
    }
}
