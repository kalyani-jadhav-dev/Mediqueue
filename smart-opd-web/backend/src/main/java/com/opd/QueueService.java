package com.opd;

import com.opd.Models.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * ALL appointment + queue business logic (booking, tokens, emergency priority, waiting time, next/skip/reinsert).
 * Patient alerts are saved through Notifier and shown inside the website (Notifications page).
 */
@Service
public class QueueService {
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("EEE, dd MMM", Locale.ENGLISH);
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("hh:mm a", Locale.ENGLISH);

    private final Repos.Appointments appts;
    private final Repos.Doctors doctors;
    private final Repos.Patients patients;
    private final Notifier notifier;
    private final Repos.Payments payments;

    @Value("${opd.zone:Asia/Kolkata}") private String zone;
    @Value("${opd.default-avg-minutes:10}") private int defaultAvg;
    @Value("${opd.emergency-priority:true}") private boolean emergencyPriority;
    @Value("${opd.default-country-code:91}") private String countryCode;
    @Value("${opd.notify-ahead:5}") private int notifyAhead; // alert the patient once when this many patients are ahead

    public QueueService(Repos.Appointments appts, Repos.Doctors doctors, Repos.Patients patients, Notifier notifier, Repos.Payments payments) {
        this.appts = appts; this.doctors = doctors; this.patients = patients; this.notifier = notifier; this.payments = payments;
    }

    // ---------- small helpers ----------
    public LocalDate today() { return LocalDate.now(ZoneId.of(zone)); }
    public LocalTime now() { return LocalTime.now(ZoneId.of(zone)); }
    public static String fmtDate(LocalDate d) { return d.format(DATE_FMT); }
    public static String fmtTime(LocalTime t) { return t.format(TIME_FMT); }
    private static boolean isWaiting(Appointment a) { return a.status == ApptStatus.BOOKED || a.status == ApptStatus.ARRIVED; }
    private void send(Patient to, String text, String category) { notifier.notify(to, category, text); }
    private Appointment get(Long id) { return appts.findById(id).orElseThrow(() -> new NoSuchElementException("Appointment not found")); }

    public String normalizeMobile(String raw) {
        String d = raw == null ? "" : raw.replaceAll("\\D", "").replaceFirst("^0+", "");
        if (d.length() == 10) d = countryCode + d;
        if (d.length() < 11 || d.length() > 15) throw new IllegalArgumentException("Invalid mobile number");
        return d;
    }

    // ---------- availability ----------
    public boolean worksOn(Doctor d, LocalDate date) {
        String day = date.getDayOfWeek().name().substring(0, 3);
        return d.available && Arrays.stream(d.availableDays.split(",")).map(String::trim).anyMatch(day::equalsIgnoreCase);
    }

    public List<LocalTime> freeSlots(Doctor d, LocalDate date) {
        if (!worksOn(d, date)) return List.of();
        Set<LocalTime> taken = new HashSet<>();
        for (Appointment a : appts.findByDoctorIdAndApptDate(d.id, date))
            if (a.status != ApptStatus.CANCELLED && a.slotTime != null) taken.add(a.slotTime);
        boolean isToday = date.equals(today());
        LocalTime nowT = now();
        List<LocalTime> out = new ArrayList<>();
        LocalTime last = d.endTime.minusMinutes(d.slotMinutes);
        for (LocalTime t = d.startTime; !t.isAfter(last); t = t.plusMinutes(d.slotMinutes)) {
            if (!(isToday && t.isBefore(nowT)) && !taken.contains(t)) out.add(t);
            if (t.plusMinutes(d.slotMinutes).isBefore(t)) break; // midnight wrap guard
        }
        return out;
    }

    public String nextSlot(Doctor d) {
        LocalDate t = today();
        for (int i = 0; i < 8; i++) {
            LocalDate day = t.plusDays(i);
            List<LocalTime> s = freeSlots(d, day);
            if (!s.isEmpty()) return (i == 0 ? "Today" : fmtDate(day)) + " at " + fmtTime(s.get(0));
        }
        return "No free slot in the next 7 days";
    }

    @Transactional
    public Doctor saveDoctor(Doctor d, boolean wasAvailable) {
        Doctor s = doctors.save(d);
        if (wasAvailable && !s.available) {
            for (Appointment a : appts.findByDoctorIdAndApptDate(s.id, today()))
                if (isWaiting(a))
                    send(a.patient, "⚠️ " + s.name + " is currently unavailable. Your token " + a.tokenNo
                            + " may be delayed. Please contact the reception for updates.", "DOCTOR_UNAVAILABLE");
        }
        return s;
    }

    // ---------- booking ----------
    @Transactional
    public Appointment book(Long patientId, Long doctorId, LocalDate date, LocalTime slot, ApptType type, boolean arrived) {
        Doctor d = doctors.lockById(doctorId).orElseThrow(() -> new NoSuchElementException("Doctor not found"));
        Patient p = patients.findById(patientId).orElseThrow(() -> new NoSuchElementException("Patient not found"));
        if (date.isBefore(today())) throw new IllegalArgumentException("Date is in the past");
        if (!worksOn(d, date)) throw new IllegalStateException(d.name + " is not available on " + fmtDate(date));

        boolean hasActive = appts.findByDoctorIdAndApptDate(doctorId, date).stream().anyMatch(a ->
                a.patient.id.equals(p.id) && (isWaiting(a) || a.status == ApptStatus.IN_PROGRESS));
        if (hasActive && type != ApptType.EMERGENCY)
            throw new IllegalStateException("You already have an active token with " + d.name + " on this date");
        if (type == ApptType.APPOINTMENT) {
            if (slot == null) throw new IllegalArgumentException("Time slot is required");
            if (!freeSlots(d, date).contains(slot)) throw new IllegalStateException("This slot is no longer available");
        }

        Appointment a = new Appointment();
        a.patient = p; a.doctor = d; a.apptDate = date; a.type = type;
        a.slotTime = type == ApptType.APPOINTMENT ? slot : null;
        a.tokenNo = appts.maxToken(doctorId, date) + 1;
        a.priority = (type == ApptType.EMERGENCY && emergencyPriority) ? 0 : 1;
        LocalTime base = a.slotTime != null ? a.slotTime : now();
        a.queueSeq = base.getHour() * 60 + base.getMinute() + a.tokenNo / 1000.0; // slot order; walk-ins by arrival time
        a.status = (arrived || type == ApptType.EMERGENCY) ? ApptStatus.ARRIVED : ApptStatus.BOOKED;
        Appointment saved = appts.save(a);

        String when = saved.slotTime != null ? fmtDate(date) + " at " + fmtTime(saved.slotTime) : "Today (" + type.name().toLowerCase() + ")";
        send(p, (type == ApptType.EMERGENCY ? "🚨 Emergency token generated" : "✅ Appointment confirmed")
                + " - " + d.name + " (" + d.specialization + "), " + when
                + ". Token No: " + saved.tokenNo + ". Open \"My Token\" to see your queue position.", "CONFIRMATION");

        if (type == ApptType.EMERGENCY) {
            List<Appointment> w = waiting(doctorId, date);
            int avg = avgMinutes(d);
            for (int i = 0; i < Math.min(w.size(), 15); i++) {
                if (w.get(i).id.equals(saved.id)) continue;
                send(w.get(i).patient, "🚨 An emergency case has been given priority with " + d.name
                        + ". Your updated position: " + i + " ahead, estimated wait ~" + (i * avg) + " min.", "EMERGENCY_DELAY");
            }
        }
        return saved;
    }

    /** Reception received the consultation fee in cash (only after the consultation is completed). */
    @Transactional
    public Appointment markCashPaid(Long id) {
        Appointment a = get(id);
        if (a.status != ApptStatus.COMPLETED) throw new IllegalStateException("Payment can be taken after the consultation is completed");
        if (a.paidAmount != null) throw new IllegalStateException("Already paid");
        if (a.doctor.fee <= 0) throw new IllegalStateException("This doctor has no consultation fee");
        a.paidAmount = (long) a.doctor.fee;
        a.payMode = "CASH";
        appts.save(a);
        Payment p = new Payment();
        p.patientId = a.patient.id; p.patientName = a.patient.name; p.doctorId = a.doctor.id; p.doctorName = a.doctor.name;
        p.apptDate = a.apptDate; p.slotTime = a.slotTime; p.amount = a.doctor.fee; p.mode = "CASH"; p.status = "PAID";
        p.appointmentId = a.id; p.paidAt = LocalDateTime.now(ZoneId.of(zone));
        payments.save(p);
        send(a.patient, "💰 Payment of ₹" + a.doctor.fee + " received at the clinic for token " + a.tokenNo + ". Thank you!", "PAYMENT");
        return a;
    }

    /** Razorpay payment (already signature-verified by the controller) for a COMPLETED consultation. */
    @Transactional
    public Appointment markOnlinePaid(Payment pay, String paymentRef) {
        Appointment a = get(pay.appointmentId);
        if (a.paidAmount != null) throw new IllegalStateException("This visit is already paid.");
        a.paidAmount = pay.amount;
        a.payMode = "ONLINE";
        appts.save(a);
        pay.status = "PAID"; pay.paymentRef = paymentRef; pay.paidAt = LocalDateTime.now(ZoneId.of(zone));
        payments.save(pay);
        send(a.patient, "💰 Payment of ₹" + pay.amount + " received online for token " + a.tokenNo + ". Thank you!", "PAYMENT");
        return a;
    }

    public void notifyRegistration(Patient p) {
        send(p, "🎉 Registration successful! Welcome, " + p.name + ". You can book an appointment or track your token anytime from this website.", "REGISTRATION");
    }

    // ---------- queue ----------
    /** Waiting patients of a doctor for a date, in serving order: emergency first, then by slot / arrival. */
    public List<Appointment> waiting(Long doctorId, LocalDate date) {
        return appts.findByDoctorIdAndApptDate(doctorId, date).stream().filter(QueueService::isWaiting)
                .sorted(Comparator.<Appointment>comparingInt(a -> a.priority)
                        .thenComparingDouble(a -> a.queueSeq).thenComparingLong(a -> a.id))
                .toList();
    }

    /** Average of the doctor's last 10 completed consultations (minutes); falls back to clinic default. */
    public int avgMinutes(Doctor d) {
        OptionalDouble avg = appts.findTop10ByDoctorIdAndStatusOrderByCompletedAtDesc(d.id, ApptStatus.COMPLETED).stream()
                .filter(a -> a.startedAt != null && a.completedAt != null)
                .mapToLong(a -> Duration.between(a.startedAt, a.completedAt).getSeconds()).filter(s -> s > 0).average();
        if (avg.isPresent()) return (int) Math.max(1, Math.ceil(avg.getAsDouble() / 60.0));
        return Math.max(1, d.avgMinutes > 0 ? d.avgMinutes : defaultAvg);
    }

    private Appointment serving(Long doctorId, LocalDate date) {
        return appts.findByDoctorIdAndApptDate(doctorId, date).stream().filter(a -> a.status == ApptStatus.IN_PROGRESS).findFirst().orElse(null);
    }

    /** Token info (people ahead, estimated wait) used by the patient's "My Token" page. */
    public Map<String, Object> info(Appointment a) {
        Appointment sv = serving(a.doctor.id, a.apptDate);
        List<Appointment> w = waiting(a.doctor.id, a.apptDate);
        int avg = avgMinutes(a.doctor), ahead = 0, wait = 0;
        for (int i = 0; i < w.size(); i++)
            if (w.get(i).id.equals(a.id)) { ahead = i; wait = i * avg + (sv != null ? avg / 2 : 0); }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("serving", sv == null ? null : sv.tokenNo);
        m.put("ahead", ahead);
        m.put("waitMinutes", wait);
        return m;
    }

    /** Everything the patient's "My Token" page needs for one appointment. */
    public Map<String, Object> track(Appointment a) {
        Map<String, Object> m = new LinkedHashMap<>(info(a));
        m.put("appointment", a);
        m.put("avgMinutes", avgMinutes(a.doctor));
        return m;
    }

    /** Live queue for the dashboards. */
    public Map<String, Object> queueView(Long doctorId) {
        Doctor d = doctors.findById(doctorId).orElseThrow(() -> new NoSuchElementException("Doctor not found"));
        LocalDate t = today();
        List<Appointment> all = appts.findByDoctorIdAndApptDate(doctorId, t);
        Appointment sv = serving(doctorId, t);
        int avg = avgMinutes(d);
        List<Appointment> w = waiting(doctorId, t);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (int i = 0; i < w.size(); i++)
            rows.add(Map.of("appointment", w.get(i), "ahead", i, "waitMinutes", i * avg + (sv != null ? avg / 2 : 0)));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("doctor", d);
        m.put("serving", sv);
        m.put("waiting", rows);
        m.put("skipped", all.stream().filter(a -> a.status == ApptStatus.SKIPPED).toList());
        m.put("completedToday", all.stream().filter(a -> a.status == ApptStatus.COMPLETED).count());
        m.put("avgMinutes", avg);
        return m;
    }

    @Transactional
    public Appointment callNext(Long doctorId) {
        LocalDate t = today();
        if (serving(doctorId, t) != null) throw new IllegalStateException("Complete the current consultation first");
        List<Appointment> w = waiting(doctorId, t);
        if (w.isEmpty()) throw new IllegalStateException("No patients waiting");
        Appointment next = w.stream().filter(a -> a.status == ApptStatus.ARRIVED).findFirst().orElse(w.get(0));
        next.status = ApptStatus.IN_PROGRESS;
        next.startedAt = LocalDateTime.now(ZoneId.of(zone));
        appts.save(next);
        notifyQueue(doctorId, next);
        return next;
    }

    @Transactional
    public Appointment complete(Long id) {
        Appointment a = get(id);
        if (a.status != ApptStatus.IN_PROGRESS) throw new IllegalStateException("Consultation is not in progress");
        a.status = ApptStatus.COMPLETED;
        a.completedAt = LocalDateTime.now(ZoneId.of(zone));
        appts.save(a);
        if (a.doctor.fee > 0 && a.paidAmount == null)
            send(a.patient, "✅ Consultation with " + a.doctor.name + " is complete. Please pay the fee of ₹" + a.doctor.fee
                    + " - online from \"My Appointments\" or at the reception counter.", "PAYMENT_DUE");
        return a;
    }

    @Transactional
    public Appointment skip(Long id) {
        Appointment a = get(id);
        if (!(isWaiting(a) || a.status == ApptStatus.IN_PROGRESS)) throw new IllegalStateException("This patient cannot be skipped");
        a.status = ApptStatus.SKIPPED;
        appts.save(a);
        send(a.patient, "⏭ Token " + a.tokenNo + " was skipped because you were not available. Please contact the reception to rejoin the queue.", "SKIPPED");
        notifyQueue(a.doctor.id, null);
        return a;
    }

    /** Puts a skipped patient back, right after the first waiting patient of the same priority. */
    @Transactional
    public Appointment reinsert(Long id) {
        Appointment a = get(id);
        if (a.status != ApptStatus.SKIPPED) throw new IllegalStateException("Only skipped patients can be reinserted");
        List<Appointment> same = waiting(a.doctor.id, a.apptDate).stream().filter(w -> w.priority == a.priority).toList();
        if (same.isEmpty()) { LocalTime n = now(); a.queueSeq = n.getHour() * 60 + n.getMinute(); }
        else a.queueSeq = same.size() == 1 ? same.get(0).queueSeq + 0.5 : (same.get(0).queueSeq + same.get(1).queueSeq) / 2;
        a.status = ApptStatus.ARRIVED;
        appts.save(a);
        notifyQueue(a.doctor.id, null);
        return a;
    }

    @Transactional
    public Appointment arrive(Long id) {
        Appointment a = get(id);
        if (a.status != ApptStatus.BOOKED) throw new IllegalStateException("Only booked appointments can be marked arrived");
        a.status = ApptStatus.ARRIVED;
        return appts.save(a);
    }

    @Transactional
    public Appointment cancel(Long id) {
        Appointment a = get(id);
        if (!isWaiting(a)) throw new IllegalStateException("Only booked / arrived appointments can be cancelled");
        a.status = ApptStatus.CANCELLED;
        appts.save(a);
        send(a.patient, "❌ Your appointment (Token " + a.tokenNo + ") with " + a.doctor.name + " on " + fmtDate(a.apptDate) + " has been cancelled.", "CANCELLATION");
        if (a.apptDate.equals(today())) notifyQueue(a.doctor.id, null);
        return a;
    }

    /** Tells the called patient it's their turn and sends position updates to the next 3 waiting patients. */
    private void notifyQueue(Long doctorId, Appointment called) {
        Doctor d = doctors.findById(doctorId).orElse(null);
        if (d == null) return;
        if (called != null)
            send(called.patient, "🔔 Token " + called.tokenNo + " - it's your turn! Please proceed to " + d.name + "'s consultation room.", "YOUR_TURN");
        List<Appointment> w = waiting(doctorId, today());
        int avg = avgMinutes(d);
        for (int i = 0; i < Math.min(3, w.size()); i++) {
            Appointment a = w.get(i);
            if (i == 0) send(a.patient, "⏰ You're next! Token " + a.tokenNo + " with " + d.name + ". Please be ready near the consultation room.", "UPCOMING_TURN");
            else send(a.patient, "📢 Queue update: Token " + a.tokenNo + " - " + i + " patients ahead, estimated wait ~" + (i * avg) + " min.", "QUEUE_UPDATE");
        }
        notifyAheadAlert(d, w, avg);
    }
    /**
     * One-time "get ready" alert: when a patient has {@code opd.notify-ahead} (default 5) or fewer patients ahead,
     * they get a single notification. Positions 0-2 already get the normal "you're next / queue update" messages
     * above, so for them we only mark the alert as done (no duplicate message).
     */
    private void notifyAheadAlert(Doctor d, List<Appointment> w, int avg) {
        for (int i = 0; i < Math.min(notifyAhead + 1, w.size()); i++) {
            Appointment a = w.get(i);
            if (a.aheadAlertSent) continue;
            if (i >= 3)
                send(a.patient, "🚶 Only " + i + " patients ahead of you! Token " + a.tokenNo + " with " + d.name
                        + " - estimated wait ~" + (i * avg) + " min. Please reach the hospital and be ready.", "FIVE_AHEAD");
            a.aheadAlertSent = true;
            appts.save(a);
        }
    }
}
