package com.opd;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

/**
 * All database tables (entities) + enums in ONE file to keep the project small.
 * Tables: users, patients, doctors, appointments (= queue tokens + consultations), notifications (= in-website patient alerts).
 */
public class Models {

    public enum Role { ADMIN, DOCTOR, RECEPTIONIST, PATIENT }
    public enum ApptType { APPOINTMENT, WALKIN, EMERGENCY }
    public enum ApptStatus { BOOKED, ARRIVED, IN_PROGRESS, COMPLETED, CANCELLED, SKIPPED }

    @Entity(name = "User")
    @Table(name = "users")
    public static class User {
        @Id @GeneratedValue(strategy = GenerationType.IDENTITY) public Long id;
        @Column(unique = true, nullable = false, length = 60) public String username;
        @JsonIgnore @Column(nullable = false) public String password; // BCrypt hash
        @Column(nullable = false) public String fullName;
        @Enumerated(EnumType.STRING) @Column(nullable = false) public Role role;
        public boolean active = true;
        public LocalDateTime createdAt = LocalDateTime.now();
    }

    @Entity(name = "Patient")
    @Table(name = "patients", indexes = @Index(columnList = "name"))
    public static class Patient {
        @Id @GeneratedValue(strategy = GenerationType.IDENTITY) public Long id;
        @Column(nullable = false) public String name;
        @Column(unique = true, nullable = false, length = 20) public String mobile; // digits with country code, e.g. 919876543210
        public int age;
        @Column(length = 10) public String gender;
        public Long userId; // login account of the patient (null = registered by reception, no website account yet)
        public LocalDateTime createdAt = LocalDateTime.now();
    }

    @Entity(name = "Doctor")
    @Table(name = "doctors")
    public static class Doctor {
        @Id @GeneratedValue(strategy = GenerationType.IDENTITY) public Long id;
        public Long userId; // login account of the doctor
        @Column(nullable = false) public String name;
        @Column(nullable = false) public String specialization;
        public String availableDays = "MON,TUE,WED,THU,FRI,SAT"; // doctor_availability (weekly)
        public LocalTime startTime = LocalTime.of(9, 0);
        public LocalTime endTime = LocalTime.of(17, 0);
        public int slotMinutes = 15;
        public int avgMinutes = 0; // 0 = use clinic default
        public boolean available = true;
        public int fee = 0; // consultation fee in rupees (0 = free, no payment needed)
    }

    @Entity(name = "Appointment")
    @Table(name = "appointments",
            uniqueConstraints = @UniqueConstraint(columnNames = {"doctor_id", "appt_date", "token_no"}),
            indexes = {@Index(columnList = "doctor_id,appt_date"), @Index(columnList = "patient_id")})
    public static class Appointment {
        @Id @GeneratedValue(strategy = GenerationType.IDENTITY) public Long id;
        @ManyToOne(optional = false) @JoinColumn(name = "patient_id") public Patient patient;
        @ManyToOne(optional = false) @JoinColumn(name = "doctor_id") public Doctor doctor;
        @Column(name = "appt_date", nullable = false) public LocalDate apptDate;
        public LocalTime slotTime;                 // null for walk-in / emergency
        @Column(name = "token_no", nullable = false) public int tokenNo;
        @Enumerated(EnumType.STRING) public ApptType type = ApptType.APPOINTMENT;
        @Enumerated(EnumType.STRING) public ApptStatus status = ApptStatus.BOOKED;
        public int priority = 1;                   // 0 = emergency (served first), 1 = normal
        public double queueSeq;                    // ordering inside the same priority
        public LocalDateTime startedAt;
        public LocalDateTime completedAt;
        public boolean aheadAlertSent = false;     // "N patients ahead" alert already sent (so it is sent only once)
        public Long paidAmount;                    // rupees; null = not paid
        public String payMode;                     // ONLINE (Razorpay) / CASH (reception)
        public LocalDateTime createdAt = LocalDateTime.now();
    }

    /** One row per payment attempt / cash receipt. status: CREATED -> PAID (or REFUND_PENDING if the slot was lost after paying). */
    @Entity(name = "Payment")
    @Table(name = "payments", indexes = @Index(columnList = "patient_id"))
    public static class Payment {
        @Id @GeneratedValue(strategy = GenerationType.IDENTITY) public Long id;
        @Column(name = "patient_id") public Long patientId;
        public String patientName;
        public Long doctorId;
        public String doctorName;
        public LocalDate apptDate;
        public LocalTime slotTime;
        public long amount;                        // rupees
        @Column(length = 10) public String mode;   // ONLINE / CASH
        @Column(length = 20) public String status;
        @Column(unique = true) public String orderId;      // Razorpay order id
        public String paymentRef;                          // Razorpay payment id
        public Long appointmentId;
        public LocalDateTime createdAt = LocalDateTime.now();
        public LocalDateTime paidAt;
    }

    /** Alert shown to the patient inside the website (replaces the old WhatsApp messages). */
    @Entity(name = "Notification")
    @Table(name = "notifications", indexes = @Index(columnList = "patient_id"))
    public static class Notification {
        @Id @GeneratedValue(strategy = GenerationType.IDENTITY) public Long id;
        @Column(name = "patient_id", nullable = false) public Long patientId;
        @Column(length = 40) public String category;   // CONFIRMATION, QUEUE_UPDATE, YOUR_TURN, ...
        @Column(length = 1000) public String body;
        public boolean seen = false;
        public LocalDateTime createdAt = LocalDateTime.now();
    }
}
