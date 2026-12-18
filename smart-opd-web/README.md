# Smart OPD Queue Management System

Everything runs on **one website** (React + Spring Boot + MySQL). There is no WhatsApp / Twilio any more.

| Who | How they use it |
|---|---|
| **Patient** | Registers on the website with mobile number + password, books appointments, tracks the live token, cancels, reads notifications |
| **Receptionist** | Registers patients who walk in, books / walk-in / emergency, marks *arrived*, cancels |
| **Doctor** | Own queue: call next, complete, skip, reinsert, emergency, availability |
| **Admin** | Stats, doctors, receptionists, all appointments, live queues |

## Run locally
Requirements: Java 17+, Maven 3.9+, Node 18+, MySQL 8.

```bash
# backend  (http://localhost:8086 - settings in src/main/resources/application.properties)
cd backend
mvn spring-boot:run

# frontend (http://localhost:5173, /api is proxied to the backend)
cd frontend
npm install
npm run dev
```
Staff login: `ADMIN_USERNAME` / `ADMIN_PASSWORD` from `application.properties`.
First steps: Admin -> Doctors -> *Add Doctor* -> Receptionists -> *Add*. Patients register themselves from the login page (**New patient? Register here**).

## Patient portal
* **Login** = mobile number (10 digits or with country code) + password.
* If reception already registered the same mobile number, the new account is linked to that existing patient record.
* Pages: **My Token** (live: now serving / patients ahead / estimated wait, refreshes every 5 s), **Book Appointment** (doctor -> date -> free slot), **My Appointments** (history, cancel while still *BOOKED*), **Notifications** (bell badge in menu).
* Notifications that patients get: booking confirmation, "you're next", queue position updates (next 3), your turn, emergency delay, skipped, cancelled, doctor unavailable.

## REST API (all need `Authorization: Bearer <jwt>` except the two public ones)
| Method & path | Roles |
|---|---|
| POST `/api/auth/login` `{username,password}` | public |
| POST `/api/auth/register-patient` `{name,mobile,age,gender,password}` | public |
| POST `/api/auth/logout` | any |
| GET `/api/me`, `/api/me/appointments`, `/api/me/appointments/{id}/track`, `/api/me/notifications` | PATIENT |
| POST `/api/me/appointments` `{doctorId,date,slot}`, `/api/me/appointments/{id}/cancel`, `/api/me/notifications/read` | PATIENT |
| GET `/api/doctors`, `/api/doctors/{id}/slots?date=` | any logged-in user |
| GET `/api/patients?q=`, `/api/patients/{id}/history`, `/api/appointments`, `/api/queue/{doctorId}` | staff only |
| POST `/api/patients`, `/api/appointments`, `/arrive`, `/cancel` | ADMIN, RECEPTIONIST (see code for the rest) |
| POST `/api/appointments/{id}/complete` `/skip` `/reinsert`, POST `/api/queue/{id}/next` | ADMIN, DOCTOR |
| `/api/admin/*` | ADMIN |

## Razorpay payments (paid AFTER the consultation)
Booking is free. The fee is paid once the doctor marks the consultation **Complete**.
1. Razorpay Dashboard -> *Account & Settings -> API Keys* -> generate **Test** keys.
2. Put them in `backend/src/main/resources/application.properties`: `razorpay.key-id=rzp_test_...` and `razorpay.key-secret=...` (or env variables `RAZORPAY_KEY_ID` / `RAZORPAY_KEY_SECRET`). Restart the backend. Never commit real keys; the secret stays on the backend only.
3. Admin -> Doctors -> Edit -> set **Consultation fee** (0 = free, no payment).
4. Flow: patient books (free) -> doctor clicks **Complete** -> patient gets a "payment due" notification and a **Payment due** box on *My Token* with a **Pay ₹X** button (Razorpay: UPI / card / netbanking). The visit becomes *Paid* only after the server verifies the Razorpay signature.
5. Or the patient pays at the counter: Receptionist -> Appointments -> **Cash received** (only for completed visits).
6. Test payment: UPI `success@razorpay`, or card `4111 1111 1111 1111` (any future expiry, any CVV).
* Admin sees everything in **Payments**, plus revenue cards on the Dashboard.
* If a visit is paid twice (e.g. cash + online), the online one shows **REFUND PENDING** - refund it from the Razorpay dashboard.
* Go live: switch to Live keys after Razorpay KYC approval.

## Queue rules
* Token = next number per doctor per day (DB row-lock -> no duplicate tokens / double-booked slots).
* Order: **EMERGENCY first**, then by slot time / walk-in arrival. Skipped patients can be reinserted.
* Waiting time = patients ahead x doctor's average of last 10 consultations (default `opd.default-avg-minutes`).
* "Call next" prefers patients marked ARRIVED.

## Deploy
`mvn clean package` -> `java -jar target/smart-opd-1.0.0.jar`; `npm run build` -> serve `dist/` with Nginx (HTTPS) and proxy `/api` to the backend. Change `jwt.secret`, DB password and admin password first, and set `cors.origins` to your site URL.

## Known limitations
* Patient accounts are **not OTP-verified** (anyone can register any mobile number). Add SMS OTP before going live.
* No login rate-limiting / "forgot password" yet (admin must reset).
* Logged-out JWTs are blacklisted in memory until restart.
* No Razorpay webhook yet: if a patient pays and closes the browser before the confirmation reaches the server, the visit stays unpaid and the payment stays CREATED - check it in the Razorpay dashboard. Add a `payment.captured` webhook before going live.
* Notifications appear when the patient has the site open (polling), not as push messages.
