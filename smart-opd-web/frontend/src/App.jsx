import { useEffect, useState } from "react";
import { Routes, Route, Navigate, NavLink, useSearchParams } from "react-router-dom";
import api, { errMsg } from "./api";
import { Dashboard, Doctors, Staff, Appointments, QueuePage, Patients, Book, DoctorHome, PatientHome, PatientBook, MyAppointments, PatientNotifications, Payments } from "./pages";
import { Brand } from "./Logo";
import Landing from "./Landing";

const HOME = { ADMIN: "/admin", DOCTOR: "/doctor", RECEPTIONIST: "/reception", PATIENT: "/patient" };

// One entry per page: [path, menu label, element]. The menu and the routes are built from the same list.
const pagesFor = (user) =>
  ({
    ADMIN: [
      ["/admin", "Dashboard", <Dashboard />],
      ["/admin/doctors", "Doctors", <Doctors admin />],
      ["/admin/staff", "Receptionists", <Staff />],
      ["/admin/appointments", "Appointments", <Appointments role="ADMIN" />],
      ["/admin/queue", "Live Queues", <QueuePage role="ADMIN" />],
      ["/admin/payments", "Payments", <Payments />],
    ],
    DOCTOR: [
      ["/doctor", "My Queue", <DoctorHome user={user} />],
      ["/doctor/patients", "Patient History", <Patients readOnly />],
    ],
    RECEPTIONIST: [
      ["/reception", "Patients", <Patients />],
      ["/reception/book", "Book / Walk-in", <Book />],
      ["/reception/appointments", "Appointments", <Appointments role="RECEPTIONIST" />],
      ["/reception/queue", "Live Queue", <QueuePage role="RECEPTIONIST" />],
      ["/reception/doctors", "Doctors", <Doctors />],
    ],
    PATIENT: [
      ["/patient", "My Token", <PatientHome user={user} />],
      ["/patient/book", "Book Appointment", <PatientBook />],
      ["/patient/appointments", "My Appointments", <MyAppointments user={user} />],
      ["/patient/notifications", "Notifications", <PatientNotifications />],
    ],
  })[user.role];

function Login({ onLogin }) {
  const [params] = useSearchParams();
  const [mode, setMode] = useState(params.get("mode") === "register" ? "register" : "login"); // login | register
  const [f, setF] = useState({ username: "", password: "" });
  const [r, setR] = useState({ name: "", mobile: "", age: "", gender: "Male", password: "", confirm: "" });
  const [err, setErr] = useState("");
  const [busy, setBusy] = useState(false);

  const finish = (data) => {
    localStorage.setItem("token", data.token);
    localStorage.setItem("user", JSON.stringify(data));
    onLogin(data);
  };

  const submit = async (e) => {
    e.preventDefault();
    setErr("");
    if (mode === "register" && r.password !== r.confirm) return setErr("Passwords do not match");
    setBusy(true);
    try {
      const { data } = mode === "login"
        ? await api.post("/auth/login", f)
        : await api.post("/auth/register-patient", { name: r.name, mobile: r.mobile, age: Number(r.age), gender: r.gender, password: r.password });
      finish(data);
    } catch (e2) {
      setErr(errMsg(e2));
    } finally {
      setBusy(false);
    }
  };

  const switchMode = (m) => { setMode(m); setErr(""); };

  return (
    <div className="login-wrap">
      <form className="card p-4" style={{ width: 380, maxWidth: "94vw" }} onSubmit={submit}>
        <div className="mb-2"><Brand size={34} /></div>
        <p className="text-muted">{mode === "login" ? "Sign in - patients use their mobile number, staff use their username" : "Patient registration"}</p>
        {err && <div className="alert alert-danger py-2">{err}</div>}
        {mode === "login" ? (<>
          <input className="form-control mb-3" placeholder="Mobile number / Username" required value={f.username}
            onChange={(e) => setF({ ...f, username: e.target.value })} />
          <input className="form-control mb-3" type="password" placeholder="Password" required value={f.password}
            onChange={(e) => setF({ ...f, password: e.target.value })} />
        </>) : (<>
          <input className="form-control mb-3" placeholder="Full name" required value={r.name} onChange={(e) => setR({ ...r, name: e.target.value })} />
          <input className="form-control mb-3" placeholder="Mobile number (this is your login)" required inputMode="numeric" value={r.mobile} onChange={(e) => setR({ ...r, mobile: e.target.value })} />
          <div className="row g-2 mb-3">
            <div className="col-6"><input className="form-control" type="number" min="0" max="120" placeholder="Age" required value={r.age} onChange={(e) => setR({ ...r, age: e.target.value })} /></div>
            <div className="col-6"><select className="form-select" value={r.gender} onChange={(e) => setR({ ...r, gender: e.target.value })}><option>Male</option><option>Female</option><option>Other</option></select></div>
          </div>
          <input className="form-control mb-3" type="password" placeholder="Password (min 8 characters)" required minLength={8} value={r.password} onChange={(e) => setR({ ...r, password: e.target.value })} />
          <input className="form-control mb-3" type="password" placeholder="Confirm password" required value={r.confirm} onChange={(e) => setR({ ...r, confirm: e.target.value })} />
        </>)}
        <button className="btn btn-primary" disabled={busy}>{busy ? "Please wait..." : mode === "login" ? "Sign in" : "Create my account"}</button>
        <button type="button" className="btn btn-link mt-2" onClick={() => switchMode(mode === "login" ? "register" : "login")}>
          {mode === "login" ? "New patient? Register here" : "Already registered? Sign in"}
        </button>
      </form>
    </div>
  );
}

export default function App() {
  const [user, setUser] = useState(() => JSON.parse(localStorage.getItem("user") || "null"));
  const [open, setOpen] = useState(false);
  const [unread, setUnread] = useState(0);

  // Patients: poll for new notifications (bell badge in the menu)
  useEffect(() => {
    if (user?.role !== "PATIENT") return;
    const load = () => api.get("/me/notifications").then((r) => setUnread(r.data.unread)).catch(() => {});
    load();
    const t = setInterval(load, 15000);
    window.addEventListener("notif-refresh", load);
    return () => { clearInterval(t); window.removeEventListener("notif-refresh", load); };
  }, [user]);

  const logout = () => {
    api.post("/auth/logout").catch(() => {}).finally(() => {
      localStorage.clear();
      setUser(null);
    });
  };

  if (!user)
    return (
      <Routes>
        <Route path="/" element={<Landing />} />
        <Route path="/login" element={<Login onLogin={setUser} />} />
        <Route path="*" element={<Navigate to="/" />} />
      </Routes>
    );

  const pages = pagesFor(user);
  return (
    <div className="d-flex">
      <aside className={"sidebar " + (open ? "open" : "")} onClick={() => setOpen(false)}>
        <div className="brand"><Brand size={24} /></div>
        {pages.map(([path, label]) => (
          <NavLink key={path} to={path} end>
            {label}
            {path.endsWith("/notifications") && unread > 0 && <span className="badge bg-danger ms-2">{unread}</span>}
          </NavLink>
        ))}
      </aside>
      <div className="flex-grow-1" style={{ minWidth: 0 }}>
        <nav className="navbar bg-white border-bottom px-3 justify-content-between">
          <div>
            <button className="btn d-lg-none me-2" onClick={() => setOpen(!open)}>☰</button>
            <span className="fw-semibold">{user.fullName}</span> <span className="badge bg-primary">{user.role}</span>
          </div>
          <button className="btn btn-outline-primary btn-sm" onClick={logout}>Logout</button>
        </nav>
        <main className="p-3 p-md-4">
          <Routes>
            <Route path="/" element={<Navigate to={HOME[user.role]} />} />
            {pages.map(([path, , el]) => <Route key={path} path={path} element={el} />)}
            <Route path="*" element={<Navigate to={HOME[user.role]} />} />
          </Routes>
        </main>
      </div>
    </div>
  );
}
