package com.hotel.config;

import com.hotel.entity.User;
import com.hotel.service.EmailService;
import com.hotel.service.LoyaltyService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;

// Han diem thuong: 00:20 moi ngay het han diem cua khach qua han; 09:00 gui email nhac khach co diem het han sau 30 ngay.
// Tat bang app.loyalty.expiry-job.enabled=false (test tat de khong chay ngam)
@Component
@ConditionalOnProperty(name = "app.loyalty.expiry-job.enabled", havingValue = "true", matchIfMissing = true)
public class PointsExpiryScheduler {

    private static final Logger log = LoggerFactory.getLogger(PointsExpiryScheduler.class);

    private final LoyaltyService loyaltyService;
    private final EmailService emailService;

    public PointsExpiryScheduler(LoyaltyService loyaltyService, EmailService emailService) {
        this.loyaltyService = loyaltyService;
        this.emailService = emailService;
    }

    // Chay ca luc khoi dong (may tat qua dem van khong bo sot)
    @Scheduled(cron = "0 20 0 * * *")
    @Scheduled(initialDelay = 90_000, fixedDelay = Long.MAX_VALUE)
    public void expire() {
        int n = loyaltyService.expireDue(LocalDate.now());
        if (n > 0) {
            log.info("Diem thuong het han: {} khach", n);
        }
    }

    @Scheduled(cron = "0 0 9 * * *")
    public void remind() {
        LocalDate on = LocalDate.now().plusDays(LoyaltyService.REMIND_DAYS_BEFORE);
        int days = loyaltyService.expiryDays();
        int sent = 0;
        for (User u : loyaltyService.holdersExpiringOn(on)) {
            if (u.getEmail() != null && !u.getEmail().endsWith(".local")) {
                emailService.sendPointsExpiring(u, u.getPointsBalance(), on, days);
                sent++;
            }
        }
        if (sent > 0) {
            log.info("Da gui {} email nhac diem sap het han", sent);
        }
    }
}
