# MediQueue – Smart Hospital Queue & Appointment Management System

**Live Demo:** [https://mediqueue-1-intj.onrender.com](https://mediqueue-1-intj.onrender.com)

MediQueue is a full-stack hospital queue-management web application that replaces the
"call out loud / stand in line" OPD experience with a digital token, a live queue, and
online payments. Patients book an appointment, watch their token move in real time, and
pay the consultation fee online or at the counter — without calling or messaging the clinic.

---

## ✨ Key Features

- **Digital token generation** — every booked appointment gets a token number instead of a
  physical slip, with the queue position and estimated wait time shown live.
- **Realistic, self-correcting wait times** — the estimated wait is recalculated continuously
  from the doctor's actual consultation speed, instead of a fixed average, so the estimate
  stays accurate as the day goes on.
- **Automatic slot reassignment** — if a patient cancels or is skipped, their slot is
  automatically reassigned to the next waiting patient, cutting down idle doctor time and
  waiting-room crowding.
- **Role-based dashboards** for every person in the clinic:
  - **Patient** — book an appointment, track the live token, pay online or at the counter.
  - **Receptionist** — register walk-ins, mark patients as arrived, record cash payments.
  - **Doctor** — call the next patient, skip, reinsert, or flag an emergency case.
  - **Admin** — manage doctors and staff, and see every queue, payment and revenue in one place.
- **Online payments with Razorpay** — patients can pay the consultation fee by UPI, card or
  netbanking as soon as they book, or any time after; the payment is verified by signature
  before an appointment is ever marked as paid. Cash payments at the counter are also supported.
- **JWT-based authentication** — secure, stateless login with role-based access control for
  every API endpoint.

---

## 🛠 Tech Stack

| Layer          | Technology                                             |
|----------------|---------------------------------------------------------|
| Backend        | Java 8, Spring Boot, Spring Security (JWT), Spring Data JPA / Hibernate |
| Database       | MySQL                                                   |
| Frontend       | React (Vite), React Router, Bootstrap                  |
| Payments       | Razorpay (order creation + signature verification)      |
| Deployment     | Render                                                  |
| Build Tools    | Maven, npm                                              |

---

## 🏗 Architecture Overview

```
┌─────────────┐        REST API (JWT)        ┌──────────────────────┐
│   React      │ ───────────────────────────▶ │   Spring Boot API    │
│  Frontend     │ ◀─────────────────────────── │  (Controllers,       │
│  (Vite)      │        JSON responses         │   Services, JPA)     │
└─────────────┘                               └──────────┬───────────┘
                                                            │
                                                     JPA / Hibernate
                                                            │
                                                   ┌────────▼────────┐
                                                   │     MySQL       │
                                                   └─────────────────┘
                                                            │
                                                   Razorpay Orders API
                                                   (payment creation +
                                                    signature verify)
```

---

## 🚀 Getting Started (Local Setup)

### Prerequisites
- Java 17+ (or the JDK your `pom.xml` targets)
- Maven 3.8+
- Node.js 18+ and npm
- MySQL 8+
- A free [Razorpay](https://razorpay.com) account for test API keys

### 1. Clone the repository
```bash
git clone https://github.com/<your-username>/mediqueue.git
cd mediqueue
```

### 2. Backend setup
```bash
cd backend
```
Update `src/main/resources/application.properties` with your own database credentials and
Razorpay **test** keys:
```properties
spring.datasource.url=jdbc:mysql://localhost:3306/mediqueue?createDatabaseIfNotExist=true
spring.datasource.username=root
spring.datasource.password=your_password

razorpay.key-id=rzp_test_xxxxxxxxxxxx
razorpay.key-secret=xxxxxxxxxxxxxxxxxxxx
```
Then run:
```bash
mvn clean spring-boot:run
```
The backend starts on `http://localhost:8086`.

### 3. Frontend setup
```bash
cd ../frontend
npm install
npm run dev
```
The frontend starts on `http://localhost:5173`.

---

## 🔑 Default Roles

| Role          | Capabilities                                                        |
|---------------|-----------------------------------------------------------------------|
| Admin         | Manage doctors, staff, view all queues, payments and revenue         |
| Doctor        | Call / skip / reinsert patients, mark emergencies, complete visits   |
| Receptionist  | Register walk-ins, mark arrivals, record cash payments               |
| Patient       | Book appointments, track live token, pay online or at the counter    |

---

## 💳 Payments

Payments are processed through **Razorpay**:
1. The patient initiates payment from their appointment (any time after booking).
2. The backend creates a Razorpay order and returns it to the frontend.
3. The patient completes payment via the Razorpay checkout (UPI, card, netbanking).
4. The backend verifies the payment signature before marking the appointment as paid —
   payment status is never trusted from the frontend alone.

Cash payments are recorded manually by the receptionist for patients who prefer to pay at
the counter.

---

## 📌 Live Demo

A deployed version of this project is available here:
👉 **[https://mediqueue-1-intj.onrender.com](https://mediqueue-1-intj.onrender.com)**

> Note: the demo runs on a free-tier instance, so the first request after a period of
> inactivity may take 30–60 seconds to wake up.

---

## 👩‍💻 Author

**Kalyani Jadhav**
B.Tech, Computer Engineering — SNJB's KBJ College of Engineering, Chandwad
[GitHub](https://github.com/kalyani-jadhav-project) · [LeetCode](https://leetcode.com/u/Kalyani-jadhav1/)

---

## 📄 License

This project was built for educational and portfolio purposes.
