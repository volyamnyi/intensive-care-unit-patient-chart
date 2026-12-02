package com.superhumans.shifthandover.config;

import com.superhumans.shifthandover.service.HandoverCalendarService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Generates calendar date keys without a browser: on startup and periodically.
 *
 * <p>The operational stop ({@code app.handover.writes-enabled=false}) is checked here as
 * well as at the HTTP boundary, because scheduled work is not an HTTP request. Failures
 * are logged and never break startup or an unrelated request.
 */
@Component
@ConditionalOnProperty(name = "app.handover.enabled", havingValue = "true")
public class HandoverCalendarScheduler {
    private static final Logger log = LoggerFactory.getLogger(HandoverCalendarScheduler.class);

    private final HandoverCalendarService calendar;
    private final boolean writesEnabled;

    public HandoverCalendarScheduler(HandoverCalendarService calendar,
            @Value("${app.handover.writes-enabled:true}") boolean writesEnabled) {
        this.calendar = calendar;
        this.writesEnabled = writesEnabled;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onStartup() {
        refresh("startup");
    }

    @Scheduled(cron = "${app.handover.calendar.cron:0 5 * * * *}")
    public void onSchedule() {
        refresh("scheduled");
    }

    private void refresh(String trigger) {
        if (!writesEnabled) {
            return;
        }
        try {
            int inserted = calendar.refreshCalendar();
            if (inserted > 0) {
                log.info("Handover calendar: {} date key(s) generated ({})", inserted, trigger);
            }
        } catch (RuntimeException failure) {
            log.warn("Handover calendar refresh skipped ({}): {}", trigger, failure.toString());
        }
    }
}