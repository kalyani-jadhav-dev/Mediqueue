package com.opd;

import com.opd.Models.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

/** All REST APIs for the website (ADMIN / DOCTOR / RECEPTIONIST / PATIENT) + global exception handler. */
@RestController
@RequestMapping("/api")
public class ApiController {
    private static final String STAFF = "hasAnyRole('ADMIN','DOCTOR','RECEPTIONIST')";
    private static final Set<String> DAYS = Set.of("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN");

    private final Repos.Users users;
    private final Repos.Patients patients;
    private final Repos.Doctors doctors;
    private final Repos.Appointments appts;
    private final Repos.Notifications notifications;
    private final Repos.Payments payments;
    private final RazorpayService razorpay;
    private final QueueService queue;
    private final PasswordEncoder enc;
    private final Security.Jwt jwt;

    public ApiController(Repos.Users users, Repos.Patients patients, Repos.Doctors doctors, Repos.Appointments appts,
                         Repos.Notifications notifications, Repos.Payments payments, RazorpayService razorpay, QueueService queue, PasswordEncoder enc, Security.Jwt jwt) {
        this.users = users; this.patients = patients; this.doctors = doctors; this.appts = appts;
        this.notifications = notifications; this.payments = payments; this.razorpay = razorpay; this.queue = queue; this.enc = enc; this.jwt = jwt;
    }

    // ---------- request DTOs ----------
    public record LoginReq(@NotBlank String username, @NotBlank String password) {}
    public record DoctorReq(String name, String specialization, String username, String password, String days,
                            LocalTime startTime, LocalTime endTime, Integer slotMinutes, Boolean available, Integer fee) {}
    public record StaffReq(@NotBlank String fullName, @NotBlank String username,
                           @NotBlank @Size(min = 8, message = "Password must be at least 8 characters") String password) {}
    public record PatientReq(@NotBlank String name, @NotBlank String mobile, @Min(0) @Max(120) int age, @NotBlank String gender) {}
    public record RegisterReq(@NotBlank String name, @NotBlank String mobile, @Min(0) @Max(120) int age, @NotBlank String gender,
                              @NotBlank @Size(min = 8, message = "Password must be at least 8 characters") String password) {}
    public record VerifyReq(@NotBlank String orderId, @NotBlank String paymentId, @NotBlank String signature) {}
    public record MyApptReq(@NotNull Long doctorId, @NotNull LocalDate date, @NotNull LocalTime slot) {}
    public record ApptReq(@NotNull Long patientId, @NotNull Long doctorId, LocalDate date, LocalTime slot, @NotNull ApptType type) {}

    // ---------- helpers ----------
    private static boolean blank(String s) { return s == null || s.isBlank(); }
    private User me(Authentication a) { return users.findByUsername(a.getName()).orElseThrow(() -> new AccessDeniedException("Unknown user")); }
    private Doctor doctor(Long id) { return doctors.findById(id).orElseThrow(() -> new NoSuchElementException("Doctor not found")); }

    /** A DOCTOR may only touch his own queue; ADMIN may touch all. */
    private void checkDoctor(Authentication auth, Doctor d) {
        User u = me(auth);
        if (u.role == Role.DOCTOR && !Objects.equals(d.userId, u.id)) throw new AccessDeniedException("This is not your queue");
    }

    private static int checkFee(Integer fee) {
        if (fee < 0 || fee > 100000) throw new IllegalArgumentException("Fee must be between 0 and 100000");
        return fee;
    }

    private void applyDoctor(Doctor d, DoctorReq r) {
        if (!blank(r.days())) {
            List<String> days = Arrays.stream(r.days().split(",")).map(x -> x.trim().toUpperCase()).filter(x -> !x.isEmpty()).toList();
            if (days.isEmpty() || !DAYS.containsAll(days)) throw new IllegalArgumentException("Days must be like MON,TUE,WED");
            d.availableDays = String.join(",", days);
        }
        if (r.startTime() != null) d.startTime = r.startTime();
        if (r.endTime() != null) d.endTime = r.endTime();
        if (r.slotMinutes() != null) {
            if (r.slotMinutes() < 5 || r.slotMinutes() > 120) throw new IllegalArgumentException("Slot minutes must be between 5 and 120");
            d.slotMinutes = r.slotMinutes();
        }
        if (r.available() != null) d.available = r.available();
        if (!d.endTime.isAfter(d.startTime)) throw new IllegalArgumentException("End time must be after start time");
    }

    // ---------- auth ----------
    private Map<String, Object> session(User u) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("token", jwt.create(u));
        m.put("username", u.username);
        m.put("fullName", u.fullName);
        m.put("role", u.role);
        m.put("doctorId", u.role == Role.DOCTOR ? doctors.findByUserId(u.id).map(d -> d.id).orElse(null) : null);
        m.put("patientId", u.role == Role.PATIENT ? patients.findByUserId(u.id).map(p -> p.id).orElse(null) : null);
        return m;
    }

    /** Patients log in with their mobile number (10 digits or with country code); staff use their username. */
    private Optional<User> findLogin(String name) {
        Optional<User> u = users.findByUsername(name);
        if (u.isPresent()) return u;
        try { return users.findByUsername(queue.normalizeMobile(name)); } catch (IllegalArgumentException e) { return Optional.empty(); }
    }

    @PostMapping("/auth/login")
    public Map<String, Object> login(@Valid @RequestBody LoginReq r) {
        User u = findLogin(r.username().trim())
                .filter(x -> x.active && enc.matches(r.password(), x.password))
                .orElseThrow(() -> new BadCredentialsException("Invalid username or password"));
        return session(u);
    }

    /** Patient self-registration from the website. The mobile number becomes the login name. */
    @PostMapping("/auth/register-patient") @Transactional
    public Map<String, Object> registerPatient(@Valid @RequestBody RegisterReq r) {
        String mobile = queue.normalizeMobile(r.mobile());
        if (users.findByUsername(mobile).isPresent()) throw new IllegalStateException("This mobile number already has an account. Please sign in.");
        Patient p = patients.findByMobile(mobile).orElse(null);
        if (p != null && p.userId != null) throw new IllegalStateException("This mobile number already has an account. Please sign in.");
        if (p == null) { // not known to the clinic yet; if reception already registered this mobile we keep that record and just link the login
            p = new Patient();
            p.mobile = mobile; p.name = r.name().trim(); p.age = r.age(); p.gender = r.gender();
        }
        User u = new User();
        u.username = mobile; u.password = enc.encode(r.password()); u.fullName = p.name; u.role = Role.PATIENT;
        users.save(u);
        p.userId = u.id;
        boolean isNew = p.id == null;
        patients.save(p);
        if (isNew) queue.notifyRegistration(p);
        return session(u);
    }

    @PostMapping("/auth/logout")
    public Map<String, String> logout(@RequestHeader("Authorization") String header) {
        jwt.revoke(header.replace("Bearer ", ""));
        return Map.of("message", "Logged out");
    }

    // ---------- admin ----------
    @GetMapping("/admin/stats") @PreAuthorize("hasRole('ADMIN')")
    public Map<String, Object> stats() {
        LocalDate t = queue.today();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("totalPatients", patients.count());
        m.put("totalDoctors", doctors.count());
        m.put("today", appts.countByApptDate(t));
        m.put("waiting", appts.countByApptDateAndStatus(t, ApptStatus.BOOKED) + appts.countByApptDateAndStatus(t, ApptStatus.ARRIVED));
        m.put("completed", appts.countByApptDateAndStatus(t, ApptStatus.COMPLETED));
        m.put("cancelled", appts.countByApptDateAndStatus(t, ApptStatus.CANCELLED));
        List<Map<String, Object>> last7 = new ArrayList<>();
        for (int i = 6; i >= 0; i--) {
            LocalDate d = t.minusDays(i);
            last7.add(Map.of("date", d.format(DateTimeFormatter.ofPattern("dd MMM")), "count", appts.countByApptDate(d)));
        }
        m.put("revenueToday", payments.sumPaidSince(t.atStartOfDay()));
        m.put("revenueMonth", payments.sumPaidSince(t.withDayOfMonth(1).atStartOfDay()));
        m.put("last7", last7);
        return m;
    }

    @PostMapping("/admin/doctors") @PreAuthorize("hasRole('ADMIN')") @Transactional
    public Doctor addDoctor(@RequestBody DoctorReq r) {
        if (blank(r.name()) || blank(r.specialization()) || blank(r.username()) || blank(r.password()))
            throw new IllegalArgumentException("Name, specialization, username and password are required");
        if (r.password().length() < 8) throw new IllegalArgumentException("Password must be at least 8 characters");
        if (users.findByUsername(r.username().trim()).isPresent()) throw new IllegalStateException("Username already exists");
        User u = new User();
        u.username = r.username().trim(); u.password = enc.encode(r.password()); u.fullName = r.name().trim(); u.role = Role.DOCTOR;
        users.save(u);
        Doctor d = new Doctor();
        d.userId = u.id; d.name = r.name().trim(); d.specialization = r.specialization().trim();
        applyDoctor(d, r);
        if (r.fee() != null) d.fee = checkFee(r.fee());
        return doctors.save(d);
    }

    @GetMapping("/admin/receptionists") @PreAuthorize("hasRole('ADMIN')")
    public List<User> receptionists() { return users.findByRole(Role.RECEPTIONIST); }

    @PostMapping("/admin/receptionists") @PreAuthorize("hasRole('ADMIN')")
    public User addReceptionist(@Valid @RequestBody StaffReq r) {
        if (users.findByUsername(r.username().trim()).isPresent()) throw new IllegalStateException("Username already exists");
        User u = new User();
        u.username = r.username().trim(); u.password = enc.encode(r.password()); u.fullName = r.fullName().trim(); u.role = Role.RECEPTIONIST;
        return users.save(u);
    }

    @PutMapping("/admin/users/{id}/active") @PreAuthorize("hasRole('ADMIN')")
    public User setActive(@PathVariable Long id, @RequestParam boolean value) {
        User u = users.findById(id).orElseThrow(() -> new NoSuchElementException("User not found"));
        if (u.role == Role.ADMIN) throw new IllegalArgumentException("Admin accounts cannot be changed here");
        u.active = value;
        return users.save(u);
    }

    @GetMapping("/admin/payments") @PreAuthorize("hasRole('ADMIN')")
    public List<Payment> paymentLog() { return payments.findTop100ByOrderByIdDesc(); }

    // ---------- doctors ----------
    @GetMapping("/doctors")
    public List<Doctor> doctors() { return doctors.findAll(); }

    @GetMapping("/doctors/{id}/slots")
    public List<String> slots(@PathVariable Long id, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return queue.freeSlots(doctor(id), date).stream().map(LocalTime::toString).toList();
    }

    @PutMapping("/doctors/{id}") @PreAuthorize("hasAnyRole('ADMIN','DOCTOR')")
    public Doctor updateDoctor(@PathVariable Long id, @RequestBody DoctorReq r, Authentication auth) {
        Doctor d = doctor(id);
        checkDoctor(auth, d);
        boolean was = d.available;
        if (me(auth).role == Role.ADMIN) { // only admin may rename
            if (!blank(r.name())) d.name = r.name().trim();
            if (!blank(r.specialization())) d.specialization = r.specialization().trim();
            if (r.fee() != null) d.fee = checkFee(r.fee()); // only admin sets the fee
        }
        applyDoctor(d, r);
        return queue.saveDoctor(d, was);
    }

    // ---------- patients ----------
    @GetMapping("/patients") @PreAuthorize(STAFF)
    public List<Patient> searchPatients(@RequestParam(name = "q", defaultValue = "") String query) {
        return patients.findTop20ByNameContainingIgnoreCaseOrMobileContaining(query.trim(), query.trim());
    }

    @PostMapping("/patients") @PreAuthorize("hasAnyRole('ADMIN','RECEPTIONIST')")
    public Patient addPatient(@Valid @RequestBody PatientReq r) {
        String mobile = queue.normalizeMobile(r.mobile());
        if (patients.findByMobile(mobile).isPresent()) throw new IllegalStateException("A patient with this mobile number is already registered");
        Patient p = new Patient();
        p.name = r.name().trim(); p.mobile = mobile; p.age = r.age(); p.gender = r.gender();
        patients.save(p);
        queue.notifyRegistration(p);
        return p;
    }

    @GetMapping("/patients/{id}/history") @PreAuthorize(STAFF)
    public List<Appointment> history(@PathVariable Long id) { return appts.findByPatientIdOrderByApptDateDescIdDesc(id); }

    // ---------- appointments ----------
    @GetMapping("/appointments") @PreAuthorize(STAFF)
    public List<Appointment> appointments(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                                          @RequestParam(required = false) Long doctorId) {
        LocalDate d = date == null ? queue.today() : date;
        List<Appointment> l = doctorId == null ? appts.findByApptDate(d) : appts.findByDoctorIdAndApptDate(doctorId, d);
        return l.stream().sorted(Comparator.comparing((Appointment a) -> a.doctor.name).thenComparingInt(a -> a.tokenNo)).toList();
    }

    @PostMapping("/appointments") @PreAuthorize("hasAnyRole('ADMIN','RECEPTIONIST','DOCTOR')")
    public Appointment book(@Valid @RequestBody ApptReq r, Authentication auth) {
        if (me(auth).role == Role.DOCTOR) {
            if (r.type() != ApptType.EMERGENCY) throw new AccessDeniedException("Doctors can only add emergency patients");
            checkDoctor(auth, doctor(r.doctorId()));
        }
        LocalDate date = r.type() == ApptType.APPOINTMENT ? r.date() : queue.today();
        if (date == null) throw new IllegalArgumentException("Date is required");
        return queue.book(r.patientId(), r.doctorId(), date, r.slot(), r.type(), r.type() != ApptType.APPOINTMENT);
    }

    @PostMapping("/appointments/{id}/arrive") @PreAuthorize("hasAnyRole('ADMIN','RECEPTIONIST')")
    public Appointment arrive(@PathVariable Long id) { return queue.arrive(id); }

    @PostMapping("/appointments/{id}/pay-cash") @PreAuthorize("hasAnyRole('ADMIN','RECEPTIONIST')")
    public Appointment payCash(@PathVariable Long id) { return queue.markCashPaid(id); }

    @PostMapping("/appointments/{id}/cancel") @PreAuthorize("hasAnyRole('ADMIN','RECEPTIONIST')")
    public Appointment cancel(@PathVariable Long id) { return queue.cancel(id); }

    @PostMapping("/appointments/{id}/complete") @PreAuthorize("hasAnyRole('ADMIN','DOCTOR')")
    public Appointment complete(@PathVariable Long id, Authentication auth) { own(auth, id); return queue.complete(id); }

    @PostMapping("/appointments/{id}/skip") @PreAuthorize("hasAnyRole('ADMIN','DOCTOR')")
    public Appointment skip(@PathVariable Long id, Authentication auth) { own(auth, id); return queue.skip(id); }

    @PostMapping("/appointments/{id}/reinsert") @PreAuthorize("hasAnyRole('ADMIN','DOCTOR')")
    public Appointment reinsert(@PathVariable Long id, Authentication auth) { own(auth, id); return queue.reinsert(id); }

    private void own(Authentication auth, Long apptId) {
        checkDoctor(auth, appts.findById(apptId).orElseThrow(() -> new NoSuchElementException("Appointment not found")).doctor);
    }

    // ---------- patient portal (/me/...) : a patient only ever sees his own data ----------
    private Patient myPatient(Authentication a) {
        User u = me(a);
        if (u.role != Role.PATIENT) throw new AccessDeniedException("Patients only");
        return patients.findByUserId(u.id).orElseThrow(() -> new NoSuchElementException("Patient profile not found"));
    }

    private Appointment myAppointment(Authentication a, Long id) {
        Patient p = myPatient(a);
        return appts.findById(id).filter(x -> x.patient.id.equals(p.id)).orElseThrow(() -> new NoSuchElementException("Appointment not found"));
    }

    @GetMapping("/me") @PreAuthorize("hasRole('PATIENT')")
    public Patient myProfile(Authentication auth) { return myPatient(auth); }

    @GetMapping("/me/appointments") @PreAuthorize("hasRole('PATIENT')")
    public List<Appointment> myAppointments(Authentication auth) {
        return appts.findByPatientIdOrderByApptDateDescIdDesc(myPatient(auth).id);
    }

    @PostMapping("/me/appointments") @PreAuthorize("hasRole('PATIENT')")
    public Appointment myBook(@Valid @RequestBody MyApptReq r, Authentication auth) {
        Patient p = myPatient(auth);
        if (r.date().isAfter(queue.today().plusDays(60))) throw new IllegalArgumentException("You can book at most 60 days ahead");
        return queue.book(p.id, r.doctorId(), r.date(), r.slot(), ApptType.APPOINTMENT, false);
    }

    /** Step 1 of paying (after the consultation): creates a Razorpay order for this visit's fee. */
    @PostMapping("/me/appointments/{id}/pay-order") @PreAuthorize("hasRole('PATIENT')")
    public Map<String, Object> payOrder(@PathVariable Long id, Authentication auth) {
        Appointment a = myAppointment(auth, id);
        if (a.status == ApptStatus.CANCELLED || a.status == ApptStatus.SKIPPED) throw new IllegalStateException("You cannot pay for a cancelled or skipped appointment");
        if (a.paidAmount != null) throw new IllegalStateException("This visit is already paid");
        if (a.doctor.fee <= 0) throw new IllegalStateException("There is no fee for this visit");

        long paise = a.doctor.fee * 100L;
        String orderId = razorpay.createOrder(paise, "opd_" + a.id + "_" + System.currentTimeMillis());
        Payment pay = new Payment();
        pay.patientId = a.patient.id; pay.patientName = a.patient.name; pay.doctorId = a.doctor.id; pay.doctorName = a.doctor.name;
        pay.apptDate = a.apptDate; pay.slotTime = a.slotTime; pay.amount = a.doctor.fee; pay.mode = "ONLINE"; pay.status = "CREATED";
        pay.orderId = orderId; pay.appointmentId = a.id;
        payments.save(pay);

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("orderId", orderId); m.put("amount", paise); m.put("currency", "INR"); m.put("keyId", razorpay.keyId());
        m.put("name", "Smart OPD"); m.put("description", "Consultation fee - " + a.doctor.name);
        return m;
    }

    /** Step 2: Razorpay says "paid" -> the server checks the signature and ONLY THEN marks the visit as paid. */
    @PostMapping("/me/payments/verify") @PreAuthorize("hasRole('PATIENT')")
    public Appointment payVerify(@Valid @RequestBody VerifyReq r, Authentication auth) {
        Patient p = myPatient(auth);
        Payment pay = payments.findByOrderId(r.orderId()).filter(x -> x.patientId.equals(p.id))
                .orElseThrow(() -> new NoSuchElementException("Payment not found"));
        if ("PAID".equals(pay.status)) return appts.findById(pay.appointmentId).orElseThrow(() -> new NoSuchElementException("Appointment not found")); // retry / double click
        if (!razorpay.verify(r.orderId(), r.paymentId(), r.signature())) throw new IllegalArgumentException("Payment verification failed");
        try {
            return queue.markOnlinePaid(pay, r.paymentId());
        } catch (IllegalStateException e) { // e.g. the clinic already took cash for this visit
            pay.status = "REFUND_PENDING"; pay.paymentRef = r.paymentId();
            payments.save(pay);
            throw new IllegalStateException(e.getMessage() + " Your online payment will be refunded.");
        }
    }

    @PostMapping("/me/appointments/{id}/cancel") @PreAuthorize("hasRole('PATIENT')")
    public Appointment myCancel(@PathVariable Long id, Authentication auth) {
        Appointment a = myAppointment(auth, id);
        if (a.status != ApptStatus.BOOKED) throw new IllegalStateException("Only appointments that are not yet checked in can be cancelled online. Please contact the reception.");
        if (a.paidAmount != null) throw new IllegalStateException("This appointment is already paid. Please contact the reception to cancel and get a refund.");
        return queue.cancel(a.id);
    }

    @GetMapping("/me/appointments/{id}/track") @PreAuthorize("hasRole('PATIENT')")
    public Map<String, Object> myTrack(@PathVariable Long id, Authentication auth) { return queue.track(myAppointment(auth, id)); }

    @GetMapping("/me/notifications") @PreAuthorize("hasRole('PATIENT')")
    public Map<String, Object> myNotifications(Authentication auth) {
        Patient p = myPatient(auth);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("unread", notifications.countByPatientIdAndSeenFalse(p.id));
        m.put("items", notifications.findTop50ByPatientIdOrderByIdDesc(p.id));
        return m;
    }

    @PostMapping("/me/notifications/read") @PreAuthorize("hasRole('PATIENT')") @Transactional
    public Map<String, String> myNotificationsRead(Authentication auth) {
        List<Notification> l = notifications.findByPatientIdAndSeenFalse(myPatient(auth).id);
        l.forEach(n -> n.seen = true);
        notifications.saveAll(l);
        return Map.of("message", "Marked as read");
    }

    // ---------- queue ----------
    @GetMapping("/queue/{doctorId}") @PreAuthorize(STAFF)
    public Map<String, Object> queueOf(@PathVariable Long doctorId) { return queue.queueView(doctorId); }

    @PostMapping("/queue/{doctorId}/next") @PreAuthorize("hasAnyRole('ADMIN','DOCTOR')")
    public Appointment next(@PathVariable Long doctorId, Authentication auth) {
        checkDoctor(auth, doctor(doctorId));
        return queue.callNext(doctorId);
    }

    // ---------- global exception handling ----------
    @RestControllerAdvice
    public static class Errors {
        private static final Logger log = LoggerFactory.getLogger(Errors.class);
        private static ResponseEntity<Map<String, String>> res(HttpStatus s, String m) { return ResponseEntity.status(s).body(Map.of("error", m)); }

        @ExceptionHandler(MethodArgumentNotValidException.class)
        ResponseEntity<Map<String, String>> invalid(MethodArgumentNotValidException e) {
            return res(HttpStatus.BAD_REQUEST, e.getBindingResult().getFieldErrors().stream()
                    .map(f -> f.getField() + ": " + f.getDefaultMessage()).collect(Collectors.joining(", ")));
        }
        @ExceptionHandler({IllegalArgumentException.class, HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
        ResponseEntity<Map<String, String>> bad(Exception e) { return res(HttpStatus.BAD_REQUEST, e instanceof IllegalArgumentException ? e.getMessage() : "Invalid request"); }
        @ExceptionHandler(NoSuchElementException.class)
        ResponseEntity<Map<String, String>> notFound(Exception e) { return res(HttpStatus.NOT_FOUND, e.getMessage()); }
        @ExceptionHandler(IllegalStateException.class)
        ResponseEntity<Map<String, String>> conflict(Exception e) { return res(HttpStatus.CONFLICT, e.getMessage()); }
        @ExceptionHandler(DataIntegrityViolationException.class)
        ResponseEntity<Map<String, String>> integrity(Exception e) { return res(HttpStatus.CONFLICT, "Duplicate or invalid data"); }
        @ExceptionHandler(AccessDeniedException.class)
        ResponseEntity<Map<String, String>> denied(Exception e) { return res(HttpStatus.FORBIDDEN, "You do not have permission to do this"); }
        @ExceptionHandler(AuthenticationException.class)
        ResponseEntity<Map<String, String>> unauthorized(Exception e) { return res(HttpStatus.UNAUTHORIZED, e.getMessage()); }
        @ExceptionHandler(Exception.class)
        ResponseEntity<Map<String, String>> other(Exception e) { log.error("Unexpected error", e); return res(HttpStatus.INTERNAL_SERVER_ERROR, "Something went wrong"); }
    }
}
