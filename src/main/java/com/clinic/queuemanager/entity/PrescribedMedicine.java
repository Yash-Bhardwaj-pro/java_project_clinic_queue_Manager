package com.clinic.queuemanager.entity;

import jakarta.persistence.*;
import java.time.LocalDate;

@Entity
@Table(name = "prescribed_medicines")
public class PrescribedMedicine {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "prescription_id", nullable = false)
    private Prescription prescription;

    @Column(name = "medicine_name", nullable = false)
    private String medicineName;

    @Column(name = "dosage_instructions")
    private String dosageInstructions;

    /** Tablets taken per day (one tablet per dose). */
    @Column(name = "daily_doses", nullable = false)
    private int dailyDoses;

    @Column(name = "total_tablets_given", nullable = false)
    private int totalTabletsGiven;

    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    @Column(name = "duration_days", nullable = false)
    private int durationDays;

    @Column(name = "course_end_date", nullable = false)
    private LocalDate courseEndDate;

    @Column(name = "last_reminder_date")
    private LocalDate lastReminderDate;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Prescription getPrescription() { return prescription; }
    public void setPrescription(Prescription prescription) { this.prescription = prescription; }
    public String getMedicineName() { return medicineName; }
    public void setMedicineName(String medicineName) { this.medicineName = medicineName; }
    public String getDosageInstructions() { return dosageInstructions; }
    public void setDosageInstructions(String dosageInstructions) { this.dosageInstructions = dosageInstructions; }
    public int getDailyDoses() { return dailyDoses; }
    public void setDailyDoses(int dailyDoses) { this.dailyDoses = dailyDoses; }
    public int getTotalTabletsGiven() { return totalTabletsGiven; }
    public void setTotalTabletsGiven(int totalTabletsGiven) { this.totalTabletsGiven = totalTabletsGiven; }
    public LocalDate getStartDate() { return startDate; }
    public void setStartDate(LocalDate startDate) { this.startDate = startDate; }
    public int getDurationDays() { return durationDays; }
    public void setDurationDays(int durationDays) { this.durationDays = durationDays; }
    public LocalDate getCourseEndDate() { return courseEndDate; }
    public void setCourseEndDate(LocalDate courseEndDate) { this.courseEndDate = courseEndDate; }
    public LocalDate getLastReminderDate() { return lastReminderDate; }
    public void setLastReminderDate(LocalDate lastReminderDate) { this.lastReminderDate = lastReminderDate; }
}
