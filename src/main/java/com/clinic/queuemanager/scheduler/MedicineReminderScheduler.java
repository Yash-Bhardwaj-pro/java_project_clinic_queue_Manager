package com.clinic.queuemanager.scheduler;

import com.clinic.queuemanager.service.MedicineReminderService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class MedicineReminderScheduler {

    private static final Logger log = LoggerFactory.getLogger(MedicineReminderScheduler.class);

    private final MedicineReminderService reminderService;

    public MedicineReminderScheduler(MedicineReminderService reminderService) {
        this.reminderService = reminderService;
    }

    @Scheduled(cron = "${clinic.reminder.cron}", zone = "${clinic.zone}")
    public void sendDailyReminders() {
        try {
            int sent = reminderService.sendDueRemindersToday();
            log.info("Medicine reminder job finished: {} reminders sent", sent);
        } catch (Exception ex) {
            log.error("Medicine reminder job failed", ex);
        }
    }
}
