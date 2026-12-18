package com.opd;

import com.opd.Models.*;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/** All Spring Data repositories in ONE file. */
public class Repos {

    public interface Users extends JpaRepository<User, Long> {
        Optional<User> findByUsername(String username);
        List<User> findByRole(Role role);
    }

    public interface Patients extends JpaRepository<Patient, Long> {
        Optional<Patient> findByMobile(String mobile);
        Optional<Patient> findByUserId(Long userId);
        List<Patient> findTop20ByNameContainingIgnoreCaseOrMobileContaining(String name, String mobile);
    }

    public interface Doctors extends JpaRepository<Doctor, Long> {
        Optional<Doctor> findByUserId(Long userId);

        /** Row lock: serialises bookings per doctor, so no duplicate tokens / double-booked slots. */
        @Lock(LockModeType.PESSIMISTIC_WRITE)
        @Query("select d from Doctor d where d.id = :id")
        Optional<Doctor> lockById(@Param("id") Long id);
    }

    public interface Appointments extends JpaRepository<Appointment, Long> {
        List<Appointment> findByDoctorIdAndApptDate(Long doctorId, LocalDate date);
        List<Appointment> findByApptDate(LocalDate date);
        List<Appointment> findByPatientIdOrderByApptDateDescIdDesc(Long patientId);
        List<Appointment> findTop10ByDoctorIdAndStatusOrderByCompletedAtDesc(Long doctorId, ApptStatus status);
        long countByApptDate(LocalDate date);
        long countByApptDateAndStatus(LocalDate date, ApptStatus status);

        @Query("select coalesce(max(a.tokenNo), 0) from Appointment a where a.doctor.id = :doctorId and a.apptDate = :date")
        int maxToken(@Param("doctorId") Long doctorId, @Param("date") LocalDate date);
    }

    public interface Payments extends JpaRepository<Payment, Long> {
        Optional<Payment> findByOrderId(String orderId);
        List<Payment> findTop100ByOrderByIdDesc();

        @Query("select coalesce(sum(p.amount), 0) from Payment p where p.status = 'PAID' and p.paidAt >= :from")
        long sumPaidSince(@Param("from") LocalDateTime from);
    }

    public interface Notifications extends JpaRepository<Notification, Long> {
        List<Notification> findTop50ByPatientIdOrderByIdDesc(Long patientId);
        long countByPatientIdAndSeenFalse(Long patientId);
        List<Notification> findByPatientIdAndSeenFalse(Long patientId);
    }
}
