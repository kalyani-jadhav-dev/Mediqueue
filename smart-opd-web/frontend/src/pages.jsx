import { useCallback, useEffect, useState } from "react";
import { BarChart, Bar, XAxis, YAxis, Tooltip, CartesianGrid, ResponsiveContainer } from "recharts";
import { Link } from "react-router-dom";
import api, { errMsg } from "./api";

const todayStr = () => new Date().toLocaleDateString("en-CA"); // yyyy-mm-dd in local time
const DAYS = ["MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN"];
const COLORS = { BOOKED: "secondary", ARRIVED: "info", IN_PROGRESS: "primary", COMPLETED: "success", CANCELLED: "danger", SKIPPED: "warning" };

// ---------- small shared helpers ----------
const Spin = () => <div className="text-center p-4"><div className="spinner-border text-primary" /></div>;
const Msg = ({ m }) => (m ? <div className={`alert alert-${m.ok ? "success" : "danger"} py-2`}>{m.text}</div> : null);
const Status = ({ s }) => <span className={`badge bg-${COLORS[s] || "secondary"}`}>{s.replace("_", " ")}</span>;
const hhmm = (t) => (t ? t.slice(0, 5) : "-");
const PayBadge = ({ a }) => a.paidAmount != null
  ? <span className="badge bg-success">Paid ₹{a.paidAmount} ({a.payMode})</span>
  : a.status === "CANCELLED" || a.status === "SKIPPED" || !(a.doctor.fee > 0) ? <span className="text-muted small">-</span>
  : <span className="badge bg-warning text-dark">Payment due ₹{a.doctor.fee}</span>;

/** Loads data from the API (optionally every `pollMs`) and gives back {data, err, reload}. */
function useLoad(fn, deps = [], pollMs = 0) {
  const [data, setData] = useState(null);
  const [err, setErr] = useState("");
  const reload = useCallback(() => fn().then((r) => { setData(r.data); setErr(""); }).catch((e) => setErr(errMsg(e))), deps); // eslint-disable-line
  useEffect(() => {
    reload();
    if (pollMs) { const t = setInterval(reload, pollMs); return () => clearInterval(t); }
  }, [reload, pollMs]);
  return { data, err, reload };
}

/** Runs an API action, shows success / error, reloads data, optional confirmation dialog. */
function useAct(reload) {
  const [msg, setMsg] = useState(null);
  const run = async (fn, okText, confirmText) => {
    if (confirmText && !window.confirm(confirmText)) return;
    try { await fn(); setMsg({ ok: true, text: okText }); reload && reload(); }
    catch (e) { setMsg({ ok: false, text: errMsg(e) }); }
  };
  return [msg, run];
}

// ---------- ADMIN: dashboard ----------
export function Dashboard() {
  const { data, err } = useLoad(() => api.get("/admin/stats"), [], 15000);
  if (err) return <div className="alert alert-danger">{err}</div>;
  if (!data) return <Spin />;
  const cards = [["Total Patients", data.totalPatients], ["Total Doctors", data.totalDoctors], ["Today's Appointments", data.today],
    ["Waiting Now", data.waiting], ["Completed Today", data.completed], ["Cancelled Today", data.cancelled],
    ["Revenue Today", "₹" + data.revenueToday], ["Revenue This Month", "₹" + data.revenueMonth]];
  return (
    <>
      <h4 className="mb-3">Dashboard</h4>
      <div className="row g-3 mb-4">
        {cards.map(([t, v]) => (
          <div className="col-6 col-lg-4 col-xl-2" key={t}>
            <div className="card"><div className="card-body"><div className="text-muted small">{t}</div><div className="fs-2 fw-bold text-primary">{v}</div></div></div>
          </div>
        ))}
      </div>
      <div className="card"><div className="card-body">
        <h6>Appointments - last 7 days</h6>
        <ResponsiveContainer width="100%" height={260}>
          <BarChart data={data.last7}><CartesianGrid strokeDasharray="3 3" /><XAxis dataKey="date" /><YAxis allowDecimals={false} /><Tooltip /><Bar dataKey="count" fill="#0d6efd" radius={[6, 6, 0, 0]} /></BarChart>
        </ResponsiveContainer>
      </div></div>
    </>
  );
}

// ---------- doctors: list, add, edit, availability ----------
function DoctorForm({ doctor, admin, availabilityOnly, onDone, onCancel }) {
  const [f, setF] = useState(doctor
    ? { ...doctor, fee: doctor.fee ?? 0, days: doctor.availableDays.split(","), startTime: hhmm(doctor.startTime), endTime: hhmm(doctor.endTime), username: "", password: "" }
    : { name: "", specialization: "", username: "", password: "", days: ["MON", "TUE", "WED", "THU", "FRI", "SAT"], startTime: "09:00", endTime: "17:00", slotMinutes: 15, available: true, fee: 0 });
  const [msg, setMsg] = useState(null);
  const set = (k, v) => setF({ ...f, [k]: v });
  const toggleDay = (d) => set("days", f.days.includes(d) ? f.days.filter((x) => x !== d) : [...f.days, d]);

  const submit = async (e) => {
    e.preventDefault();
    const body = { name: f.name, specialization: f.specialization, username: f.username, password: f.password,
      days: f.days.join(","), startTime: f.startTime, endTime: f.endTime, slotMinutes: Number(f.slotMinutes), available: f.available, fee: Number(f.fee) };
    try {
      if (doctor) await api.put(`/doctors/${doctor.id}`, body); else await api.post("/admin/doctors", body);
      onDone();
    } catch (e2) { setMsg({ ok: false, text: errMsg(e2) }); }
  };

  return (
    <form onSubmit={submit}>
      <Msg m={msg} />
      <div className="row g-2">
        {admin && !availabilityOnly && (<>
          <div className="col-md-6"><input className="form-control" placeholder="Doctor name (e.g. Dr. Sharma)" required value={f.name} onChange={(e) => set("name", e.target.value)} /></div>
          <div className="col-md-6"><input className="form-control" placeholder="Specialization" required value={f.specialization} onChange={(e) => set("specialization", e.target.value)} /></div>
        </>)}
        {!doctor && (<>
          <div className="col-md-6"><input className="form-control" placeholder="Login username" required value={f.username} onChange={(e) => set("username", e.target.value)} /></div>
          <div className="col-md-6"><input className="form-control" type="password" placeholder="Password (min 8 chars)" required minLength={8} value={f.password} onChange={(e) => set("password", e.target.value)} /></div>
        </>)}
        {admin && !availabilityOnly && <div className="col-md-4"><label className="small text-muted">Consultation fee (₹) - 0 = free</label>
          <input type="number" min="0" className="form-control" value={f.fee} onChange={(e) => set("fee", e.target.value)} /></div>}
        <div className="col-12">
          {DAYS.map((d) => (
            <label key={d} className="me-3"><input type="checkbox" className="form-check-input me-1" checked={f.days.includes(d)} onChange={() => toggleDay(d)} />{d}</label>
          ))}
        </div>
        <div className="col-4"><label className="small text-muted">Start</label><input type="time" className="form-control" value={f.startTime} onChange={(e) => set("startTime", e.target.value)} /></div>
        <div className="col-4"><label className="small text-muted">End</label><input type="time" className="form-control" value={f.endTime} onChange={(e) => set("endTime", e.target.value)} /></div>
        <div className="col-4"><label className="small text-muted">Slot (min)</label><input type="number" min="5" max="120" className="form-control" value={f.slotMinutes} onChange={(e) => set("slotMinutes", e.target.value)} /></div>
        <div className="col-12 form-check form-switch ms-2">
          <input type="checkbox" className="form-check-input" id="av" checked={f.available} onChange={(e) => set("available", e.target.checked)} />
          <label className="form-check-label" htmlFor="av">Available for appointments</label>
        </div>
        <div className="col-12">
          <button className="btn btn-primary me-2">Save</button>
          {onCancel && <button type="button" className="btn btn-light" onClick={onCancel}>Cancel</button>}
        </div>
      </div>
    </form>
  );
}

export function Doctors({ admin }) {
  const { data, err, reload } = useLoad(() => api.get("/doctors"));
  const [edit, setEdit] = useState(null); // a doctor, "new" or null
  if (!data) return err ? <div className="alert alert-danger">{err}</div> : <Spin />;
  return (
    <>
      <div className="d-flex justify-content-between mb-3">
        <h4>Doctors</h4>
        {admin && <button className="btn btn-primary" onClick={() => setEdit("new")}>+ Add Doctor</button>}
      </div>
      {edit && <div className="card mb-3"><div className="card-body">
        <DoctorForm doctor={edit === "new" ? null : edit} admin={admin} onCancel={() => setEdit(null)} onDone={() => { setEdit(null); reload(); }} />
      </div></div>}
      <div className="card"><div className="table-responsive"><table className="table align-middle mb-0">
        <thead><tr><th>Name</th><th>Specialization</th><th>Days</th><th>Timings</th><th>Slot</th><th>Fee</th><th>Status</th>{admin && <th />}</tr></thead>
        <tbody>{data.map((d) => (
          <tr key={d.id}><td>{d.name}</td><td>{d.specialization}</td><td>{d.availableDays}</td><td>{hhmm(d.startTime)} - {hhmm(d.endTime)}</td><td>{d.slotMinutes} min</td><td>{d.fee > 0 ? "₹" + d.fee : "Free"}</td>
            <td><span className={`badge bg-${d.available ? "success" : "secondary"}`}>{d.available ? "Available" : "Unavailable"}</span></td>
            {admin && <td><button className="btn btn-sm btn-outline-primary" onClick={() => setEdit(d)}>Edit</button></td>}</tr>
        ))}</tbody>
      </table></div></div>
    </>
  );
}

// ---------- ADMIN: receptionist accounts ----------
export function Staff() {
  const { data, err, reload } = useLoad(() => api.get("/admin/receptionists"));
  const [f, setF] = useState({ fullName: "", username: "", password: "" });
  const [msg, run] = useAct(reload);
  const add = (e) => { e.preventDefault(); run(async () => { await api.post("/admin/receptionists", f); setF({ fullName: "", username: "", password: "" }); }, "Receptionist added"); };
  return (
    <>
      <h4 className="mb-3">Receptionist accounts</h4>
      <Msg m={msg} />
      <form className="card card-body mb-3" onSubmit={add}><div className="row g-2">
        <div className="col-md-4"><input className="form-control" placeholder="Full name" required value={f.fullName} onChange={(e) => setF({ ...f, fullName: e.target.value })} /></div>
        <div className="col-md-3"><input className="form-control" placeholder="Username" required value={f.username} onChange={(e) => setF({ ...f, username: e.target.value })} /></div>
        <div className="col-md-3"><input className="form-control" type="password" placeholder="Password (min 8)" required minLength={8} value={f.password} onChange={(e) => setF({ ...f, password: e.target.value })} /></div>
        <div className="col-md-2"><button className="btn btn-primary w-100">Add</button></div>
      </div></form>
      {err && <div className="alert alert-danger">{err}</div>}
      {!data ? <Spin /> : (
        <div className="card"><table className="table mb-0"><thead><tr><th>Name</th><th>Username</th><th>Status</th><th /></tr></thead>
          <tbody>{data.map((u) => (
            <tr key={u.id}><td>{u.fullName}</td><td>{u.username}</td>
              <td><span className={`badge bg-${u.active ? "success" : "secondary"}`}>{u.active ? "Active" : "Disabled"}</span></td>
              <td><button className="btn btn-sm btn-outline-secondary" onClick={() => run(() => api.put(`/admin/users/${u.id}/active`, null, { params: { value: !u.active } }), "Updated", `${u.active ? "Disable" : "Enable"} ${u.fullName}?`)}>{u.active ? "Disable" : "Enable"}</button></td></tr>
          ))}</tbody></table></div>
      )}
    </>
  );
}

// ---------- appointments table ----------
export function Appointments({ role }) {
  const [date, setDate] = useState(todayStr());
  const { data, err, reload } = useLoad(() => api.get("/appointments", { params: { date } }), [date], 10000);
  const [msg, run] = useAct(reload);
  return (
    <>
      <div className="d-flex justify-content-between align-items-center mb-3">
        <h4 className="mb-0">Appointments</h4>
        <input type="date" className="form-control w-auto" value={date} onChange={(e) => setDate(e.target.value)} />
      </div>
      <Msg m={msg} />
      {err && <div className="alert alert-danger">{err}</div>}
      {!data ? <Spin /> : (
        <div className="card"><div className="table-responsive"><table className="table align-middle mb-0">
          <thead><tr><th>Token</th><th>Patient</th><th>Mobile</th><th>Doctor</th><th>Slot</th><th>Type</th><th>Status</th><th>Payment</th><th /></tr></thead>
          <tbody>{data.length === 0 && <tr><td colSpan="9" className="text-center text-muted p-4">No appointments</td></tr>}
            {data.map((a) => (
              <tr key={a.id}><td className="fw-bold">{a.tokenNo}</td><td>{a.patient.name}</td><td>{a.patient.mobile}</td><td>{a.doctor.name}</td>
                <td>{hhmm(a.slotTime)}</td><td>{a.type}</td><td><Status s={a.status} /></td><td><PayBadge a={a} /></td>
                <td className="text-nowrap">
                  {(role === "ADMIN" || role === "RECEPTIONIST") && a.doctor.fee > 0 && a.paidAmount == null && a.status === "COMPLETED" && <button className="btn btn-sm btn-outline-success me-1" onClick={() => run(() => api.post(`/appointments/${a.id}/pay-cash`), "Cash payment recorded", `Received ₹${a.doctor.fee} in cash from ${a.patient.name}?`)}>Cash received</button>}
                  {(role === "ADMIN" || role === "RECEPTIONIST") && a.status === "BOOKED" && <button className="btn btn-sm btn-outline-info me-1" onClick={() => run(() => api.post(`/appointments/${a.id}/arrive`), "Marked arrived")}>Arrived</button>}
                  {(role === "ADMIN" || role === "RECEPTIONIST") && ["BOOKED", "ARRIVED"].includes(a.status) && <button className="btn btn-sm btn-outline-danger" onClick={() => run(() => api.post(`/appointments/${a.id}/cancel`), "Appointment cancelled", "Cancel this appointment?")}>Cancel</button>}
                </td></tr>
            ))}</tbody>
        </table></div></div>
      )}
    </>
  );
}

// ---------- live queue (admin monitor / doctor console / receptionist view) ----------
export function QueuePage({ fixedDoctor, role }) {
  const docs = useLoad(() => api.get("/doctors"));
  const [sel, setSel] = useState(fixedDoctor || "");
  useEffect(() => { if (!sel && docs.data?.length) setSel(docs.data[0].id); }, [docs.data, sel]);
  const q = useLoad(() => (sel ? api.get(`/queue/${sel}`) : Promise.resolve({ data: null })), [sel], 5000); // live: refresh every 5 s
  const [msg, run] = useAct(q.reload);
  const medical = role === "DOCTOR" || role === "ADMIN";
  const front = role === "RECEPTIONIST" || role === "ADMIN";
  const v = q.data;
  const post = (url, ok, confirm) => run(() => api.post(url), ok, confirm);

  return (
    <>
      <div className="d-flex flex-wrap justify-content-between align-items-center mb-3 gap-2">
        <h4 className="mb-0">{fixedDoctor ? "My Queue" : "Live Queue"}</h4>
        {!fixedDoctor && docs.data && (
          <select className="form-select w-auto" value={sel} onChange={(e) => setSel(e.target.value)}>
            {docs.data.map((d) => <option key={d.id} value={d.id}>{d.name} - {d.specialization}</option>)}
          </select>
        )}
      </div>
      <Msg m={msg} />
      {q.err && <div className="alert alert-danger">{q.err}</div>}
      {!v ? (sel ? <Spin /> : <div className="text-muted">No doctors yet.</div>) : (
        <>
          <div className="row g-3 mb-3">
            <div className="col-md-6"><div className="card h-100"><div className="card-body">
              <div className="text-muted small">Now serving</div>
              {v.serving ? (<>
                <div className="token">Token {v.serving.tokenNo}</div>
                <div>{v.serving.patient.name} ({v.serving.patient.age} y, {v.serving.patient.gender})</div>
                {medical && <div className="mt-2">
                  <button className="btn btn-success btn-sm me-2" onClick={() => post(`/appointments/${v.serving.id}/complete`, "Consultation completed")}>Complete</button>
                  <button className="btn btn-outline-warning btn-sm" onClick={() => post(`/appointments/${v.serving.id}/skip`, "Patient skipped", "Skip this patient?")}>Skip</button>
                </div>}
              </>) : <div className="fs-5 text-muted">Nobody yet</div>}
              {medical && !v.serving && <button className="btn btn-primary mt-2" disabled={v.waiting.length === 0} onClick={() => post(`/queue/${sel}/next`, "Next patient called")}>Call Next Patient</button>}
            </div></div></div>
            <div className="col-md-6"><div className="card h-100"><div className="card-body">
              <div className="row text-center">
                <div className="col-4"><div className="fs-3 fw-bold text-primary">{v.waiting.length}</div><div className="small text-muted">Waiting</div></div>
                <div className="col-4"><div className="fs-3 fw-bold text-primary">{v.completedToday}</div><div className="small text-muted">Completed</div></div>
                <div className="col-4"><div className="fs-3 fw-bold text-primary">{v.avgMinutes}m</div><div className="small text-muted">Avg consult</div></div>
              </div>
            </div></div></div>
          </div>
          <div className="card mb-3"><div className="card-header bg-white fw-semibold">Waiting list</div><div className="table-responsive"><table className="table align-middle mb-0">
            <thead><tr><th>#</th><th>Token</th><th>Patient</th><th>Type</th><th>Status</th><th>Ahead</th><th>Est. wait</th><th /></tr></thead>
            <tbody>{v.waiting.length === 0 && <tr><td colSpan="8" className="text-center text-muted p-3">Queue is empty</td></tr>}
              {v.waiting.map((w, i) => (
                <tr key={w.appointment.id}><td>{i + 1}</td><td className="fw-bold">{w.appointment.tokenNo}</td><td>{w.appointment.patient.name}</td>
                  <td>{w.appointment.type === "EMERGENCY" ? <span className="badge bg-danger">EMERGENCY</span> : w.appointment.type}</td>
                  <td><Status s={w.appointment.status} /></td><td>{w.ahead}</td><td>~{w.waitMinutes} min</td>
                  <td className="text-nowrap">
                    {front && w.appointment.status === "BOOKED" && <button className="btn btn-sm btn-outline-info me-1" onClick={() => post(`/appointments/${w.appointment.id}/arrive`, "Marked arrived")}>Arrived</button>}
                    {medical && <button className="btn btn-sm btn-outline-warning me-1" onClick={() => post(`/appointments/${w.appointment.id}/skip`, "Patient skipped", "Skip this patient?")}>Skip</button>}
                    {front && <button className="btn btn-sm btn-outline-danger" onClick={() => post(`/appointments/${w.appointment.id}/cancel`, "Cancelled", "Cancel this appointment?")}>Cancel</button>}
                  </td></tr>
              ))}</tbody>
          </table></div></div>
          {v.skipped.length > 0 && (
            <div className="card"><div className="card-header bg-white fw-semibold">Skipped patients</div><table className="table align-middle mb-0"><tbody>
              {v.skipped.map((a) => (
                <tr key={a.id}><td className="fw-bold">Token {a.tokenNo}</td><td>{a.patient.name}</td>
                  <td className="text-end">{medical && <button className="btn btn-sm btn-outline-primary" onClick={() => post(`/appointments/${a.id}/reinsert`, "Patient reinserted into the queue")}>Reinsert</button>}</td></tr>
              ))}</tbody></table></div>
          )}
        </>
      )}
    </>
  );
}

// ---------- patients: search / register / history ----------
export function Patients({ readOnly }) {
  const [q, setQ] = useState("");
  const { data, err, reload } = useLoad(() => api.get("/patients", { params: { q } }), [q]);
  const [f, setF] = useState({ name: "", mobile: "", age: "", gender: "Male" });
  const [msg, run] = useAct(reload);
  const [hist, setHist] = useState(null);

  const add = (e) => {
    e.preventDefault();
    run(async () => { await api.post("/patients", { ...f, age: Number(f.age) }); setF({ name: "", mobile: "", age: "", gender: "Male" }); }, "Patient registered");
  };
  const showHistory = async (p) => {
    try { const r = await api.get(`/patients/${p.id}/history`); setHist({ p, rows: r.data }); } catch (e) { setHist(null); }
  };

  return (
    <>
      <h4 className="mb-3">{readOnly ? "Patient History" : "Patients"}</h4>
      <Msg m={msg} />
      {!readOnly && (
        <form className="card card-body mb-3" onSubmit={add}><div className="row g-2">
          <div className="col-md-3"><input className="form-control" placeholder="Full name" required value={f.name} onChange={(e) => setF({ ...f, name: e.target.value })} /></div>
          <div className="col-md-3"><input className="form-control" placeholder="Mobile (10 digits or with country code)" required value={f.mobile} onChange={(e) => setF({ ...f, mobile: e.target.value })} /></div>
          <div className="col-md-2"><input className="form-control" type="number" min="0" max="120" placeholder="Age" required value={f.age} onChange={(e) => setF({ ...f, age: e.target.value })} /></div>
          <div className="col-md-2"><select className="form-select" value={f.gender} onChange={(e) => setF({ ...f, gender: e.target.value })}><option>Male</option><option>Female</option><option>Other</option></select></div>
          <div className="col-md-2"><button className="btn btn-primary w-100">Register</button></div>
        </div></form>
      )}
      <input className="form-control mb-3" placeholder="Search by name or mobile..." value={q} onChange={(e) => setQ(e.target.value)} />
      {err && <div className="alert alert-danger">{err}</div>}
      {!data ? <Spin /> : (
        <div className="card mb-3"><div className="table-responsive"><table className="table align-middle mb-0">
          <thead><tr><th>Name</th><th>Mobile</th><th>Age</th><th>Gender</th><th /></tr></thead>
          <tbody>{data.length === 0 && <tr><td colSpan="5" className="text-center text-muted p-3">No patients found</td></tr>}
            {data.map((p) => <tr key={p.id}><td>{p.name}</td><td>{p.mobile}</td><td>{p.age}</td><td>{p.gender}</td>
              <td><button className="btn btn-sm btn-outline-primary" onClick={() => showHistory(p)}>History</button></td></tr>)}</tbody>
        </table></div></div>
      )}
      {hist && (
        <div className="card"><div className="card-header bg-white fw-semibold">History - {hist.p.name}</div><table className="table mb-0">
          <thead><tr><th>Date</th><th>Doctor</th><th>Token</th><th>Type</th><th>Status</th></tr></thead>
          <tbody>{hist.rows.length === 0 && <tr><td colSpan="5" className="text-center text-muted p-3">No visits yet</td></tr>}
            {hist.rows.map((a) => <tr key={a.id}><td>{a.apptDate}</td><td>{a.doctor.name}</td><td>{a.tokenNo}</td><td>{a.type}</td><td><Status s={a.status} /></td></tr>)}</tbody></table></div>
      )}
    </>
  );
}

// ---------- book appointment / walk-in / emergency ----------
export function Book({ fixedDoctor, emergencyOnly }) {
  const [search, setSearch] = useState("");
  const pts = useLoad(() => api.get("/patients", { params: { q: search } }), [search]);
  const docs = useLoad(() => api.get("/doctors"));
  const [f, setF] = useState({ patient: null, doctorId: fixedDoctor || "", type: emergencyOnly ? "EMERGENCY" : "APPOINTMENT", date: todayStr(), slot: "" });
  const slots = useLoad(() => (f.type === "APPOINTMENT" && f.doctorId ? api.get(`/doctors/${f.doctorId}/slots`, { params: { date: f.date } }) : Promise.resolve({ data: [] })), [f.doctorId, f.date, f.type]);
  const [msg, setMsg] = useState(null);

  const submit = async (e) => {
    e.preventDefault();
    if (!f.patient) return setMsg({ ok: false, text: "Select a patient first" });
    try {
      const r = await api.post("/appointments", { patientId: f.patient.id, doctorId: Number(f.doctorId), type: f.type, date: f.date, slot: f.slot || null });
      setMsg({ ok: true, text: `Token ${r.data.tokenNo} generated for ${f.patient.name}. The patient was notified in the portal.` });
      setF({ ...f, patient: null, slot: "" });
      slots.reload();
    } catch (e2) { setMsg({ ok: false, text: errMsg(e2) }); }
  };

  return (
    <>
      {!emergencyOnly && <h4 className="mb-3">Book Appointment / Walk-in / Emergency</h4>}
      <Msg m={msg} />
      <form className={emergencyOnly ? "" : "card card-body"} onSubmit={submit}>
        <label className="small text-muted">1. Patient (search by name or mobile)</label>
        <input className="form-control mb-2" placeholder="Search..." value={search} onChange={(e) => setSearch(e.target.value)} />
        <div className="mb-3" style={{ maxHeight: 130, overflowY: "auto" }}>
          {(pts.data || []).map((p) => (
            <button type="button" key={p.id} className={`btn btn-sm me-1 mb-1 ${f.patient?.id === p.id ? "btn-primary" : "btn-outline-secondary"}`} onClick={() => setF({ ...f, patient: p })}>{p.name} - {p.mobile}</button>
          ))}
        </div>
        <div className="row g-2">
          {!fixedDoctor && <div className="col-md-4"><label className="small text-muted">2. Doctor</label>
            <select className="form-select" required value={f.doctorId} onChange={(e) => setF({ ...f, doctorId: e.target.value, slot: "" })}>
              <option value="">Select doctor</option>{(docs.data || []).filter((d) => d.available).map((d) => <option key={d.id} value={d.id}>{d.name} - {d.specialization}</option>)}
            </select></div>}
          {!emergencyOnly && <div className="col-md-4"><label className="small text-muted">Type</label>
            <select className="form-select" value={f.type} onChange={(e) => setF({ ...f, type: e.target.value, slot: "" })}>
              <option value="APPOINTMENT">Appointment (slot)</option><option value="WALKIN">Walk-in (today)</option><option value="EMERGENCY">Emergency (priority)</option>
            </select></div>}
          {f.type === "APPOINTMENT" && <div className="col-md-4"><label className="small text-muted">Date</label>
            <input type="date" className="form-control" min={todayStr()} value={f.date} onChange={(e) => setF({ ...f, date: e.target.value, slot: "" })} /></div>}
        </div>
        {f.type === "APPOINTMENT" && f.doctorId && (
          <div className="mt-3"><label className="small text-muted d-block">3. Free time slot</label>
            {(slots.data || []).length === 0 && <span className="text-muted">No free slots on this date</span>}
            {(slots.data || []).map((s) => <button type="button" key={s} className={`btn btn-sm me-1 mb-1 ${f.slot === s ? "btn-primary" : "btn-outline-primary"}`} onClick={() => setF({ ...f, slot: s })}>{s}</button>)}
          </div>
        )}
        <div className="mt-3">
          <button className={`btn ${f.type === "EMERGENCY" ? "btn-danger" : "btn-primary"}`} disabled={f.type === "APPOINTMENT" && !f.slot}>
            {f.type === "EMERGENCY" ? "Add Emergency Patient" : "Generate Token"}
          </button>
        </div>
      </form>
    </>
  );
}

// ---------- ADMIN: payments ----------
export function Payments() {
  const { data, err } = useLoad(() => api.get("/admin/payments"), [], 10000);
  if (err) return <div className="alert alert-danger">{err}</div>;
  if (!data) return <Spin />;
  const color = { PAID: "success", CREATED: "secondary", REFUND_PENDING: "danger" };
  return (
    <>
      <h4 className="mb-1">Payments (latest 100)</h4>
      <p className="text-muted small">CREATED = patient opened the payment but did not finish. <b>REFUND_PENDING</b> = the patient paid online but the visit was already paid (e.g. cash at reception) - refund it from the Razorpay dashboard (use the payment id).</p>
      <div className="card"><div className="table-responsive"><table className="table table-sm align-middle mb-0">
        <thead><tr><th>Time</th><th>Patient</th><th>Doctor</th><th>Visit</th><th>Amount</th><th>Mode</th><th>Status</th><th>Razorpay payment id</th></tr></thead>
        <tbody>{data.length === 0 && <tr><td colSpan="8" className="text-center text-muted p-4">No payments yet</td></tr>}
          {data.map((p) => (
            <tr key={p.id}><td className="text-nowrap">{p.createdAt.replace("T", " ").slice(0, 16)}</td><td>{p.patientName}</td><td>{p.doctorName}</td>
              <td className="text-nowrap">{p.apptDate} {hhmm(p.slotTime)}</td><td>₹{p.amount}</td><td>{p.mode}</td>
              <td><span className={`badge bg-${color[p.status] || "secondary"}`}>{p.status.replace("_", " ")}</span></td><td className="small">{p.paymentRef || "-"}</td></tr>
          ))}</tbody>
      </table></div></div>
    </>
  );
}

// ---------- DOCTOR: my queue + emergency + availability ----------
export function DoctorHome({ user }) {
  const docs = useLoad(() => api.get("/doctors"));
  if (!user.doctorId) return <div className="alert alert-warning">Your account has no doctor profile. Please contact the admin.</div>;
  const mine = docs.data?.find((d) => d.id === user.doctorId);
  return (
    <>
      <QueuePage fixedDoctor={user.doctorId} role="DOCTOR" />
      <div className="row g-3 mt-1">
        <div className="col-lg-6"><div className="card h-100"><div className="card-body"><h6 className="text-danger">🚨 Add emergency patient</h6>
          <Book fixedDoctor={user.doctorId} emergencyOnly /></div></div></div>
        <div className="col-lg-6"><div className="card h-100"><div className="card-body"><h6>My availability</h6>
          {mine ? <DoctorForm key={mine.id + String(mine.available)} doctor={mine} availabilityOnly onDone={docs.reload} /> : <Spin />}</div></div></div>
      </div>
    </>
  );
}

// =====================================================================
//                           PATIENT PORTAL
// =====================================================================
const ACTIVE = ["BOOKED", "ARRIVED", "IN_PROGRESS"];
const niceDate = (d) => new Date(d + "T00:00:00").toLocaleDateString("en-IN", { weekday: "short", day: "2-digit", month: "short" });
const plusDays = (n) => { const d = new Date(); d.setDate(d.getDate() + n); return d.toLocaleDateString("en-CA"); };

/** Pay the consultation fee of a COMPLETED visit with Razorpay. Returns [message, pay(appointment), id-being-paid]. */
function usePay(user, reload) {
  const [msg, setMsg] = useState(null);
  const [busy, setBusy] = useState(null);
  const pay = async (a) => {
    setMsg(null);
    setBusy(a.id);
    try {
      const { data: o } = await api.post(`/me/appointments/${a.id}/pay-order`);
      if (!window.Razorpay) throw new Error("Razorpay could not be loaded. Check your internet connection and refresh.");
      const rzp = new window.Razorpay({
        key: o.keyId, amount: o.amount, currency: o.currency, name: o.name, description: o.description, order_id: o.orderId,
        prefill: { name: user.fullName, contact: user.username },
        theme: { color: "#0d6efd" },
        handler: async (resp) => {
          try {
            await api.post("/me/payments/verify", { orderId: resp.razorpay_order_id, paymentId: resp.razorpay_payment_id, signature: resp.razorpay_signature });
            setMsg({ ok: true, text: `Payment of ₹${a.doctor.fee} successful. Thank you!` });
          } catch (e) { setMsg({ ok: false, text: errMsg(e) }); }
          setBusy(null);
          reload();
        },
        modal: { ondismiss: () => setBusy(null) },
      });
      rzp.on("payment.failed", (resp) => { setMsg({ ok: false, text: resp.error?.description || "Payment failed. Please try again." }); setBusy(null); });
      rzp.open();
    } catch (e) { setMsg({ ok: false, text: errMsg(e) }); setBusy(null); }
  };
  return [msg, pay, busy];
}

/** Live status of ONE token: position in queue, patients ahead, estimated wait. Refreshes every 5 s. */
function TrackCard({ appt }) {
  const t = useLoad(() => api.get(`/me/appointments/${appt.id}/track`), [appt.id], 5000);
  if (t.err) return <div className="alert alert-danger">{t.err}</div>;
  if (!t.data) return <Spin />;
  const a = t.data.appointment;
  const myTurn = a.status === "IN_PROGRESS";
  return (
    <div className={`card mb-3 ${myTurn ? "border-success" : ""}`}><div className="card-body">
      {myTurn && <div className="alert alert-success"><b>🔔 It's your turn!</b> Please go to {a.doctor.name}'s consultation room now.</div>}
      <div className="d-flex flex-wrap justify-content-between align-items-start gap-2">
        <div>
          <div className="text-muted small">Your token</div>
          <div className="token">{a.tokenNo}</div>
          <div>{a.doctor.name} <span className="text-muted">({a.doctor.specialization})</span></div>
          <div className="text-muted small">{niceDate(a.apptDate)}{a.slotTime ? ` at ${hhmm(a.slotTime)}` : ""}</div>
        </div>
        <div className="text-end"><Status s={a.status} /><div className="mt-1"><PayBadge a={a} /></div></div>
      </div>
      {!myTurn && (
        <div className="row text-center mt-3 g-2">
          <div className="col-4"><div className="fs-3 fw-bold text-primary">{t.data.serving ?? "-"}</div><div className="small text-muted">Now serving</div></div>
          <div className="col-4"><div className="fs-3 fw-bold text-primary">{t.data.ahead}</div><div className="small text-muted">Patients ahead</div></div>
          <div className="col-4"><div className="fs-3 fw-bold text-primary">~{t.data.waitMinutes} min</div><div className="small text-muted">Est. wait</div></div>
        </div>
      )}
      {a.status === "BOOKED" && <div className="text-muted small mt-3">When you reach the clinic, tell the reception so you are marked as <b>arrived</b>. Arrived patients are called first.</div>}
      {a.status === "ARRIVED" && t.data.ahead === 0 && <div className="alert alert-info mt-3 mb-0 py-2">⏰ You're next! Please be ready near the consultation room.</div>}
    </div></div>
  );
}

// ---------- PATIENT: home = today's token ----------
export function PatientHome({ user }) {
  const list = useLoad(() => api.get("/me/appointments"), [], 10000);
  const [payMsg, pay, payBusy] = usePay(user, list.reload);
  if (list.err) return <div className="alert alert-danger">{list.err}</div>;
  if (!list.data) return <Spin />;
  const today = todayStr();
  const current = list.data.filter((a) => a.apptDate === today && ACTIVE.includes(a.status));
  const due = list.data.filter((a) => a.status !== "CANCELLED" && a.status !== "SKIPPED" && a.paidAmount == null && a.doctor.fee > 0);
  const upcoming = list.data.filter((a) => a.apptDate > today && a.status === "BOOKED").reverse();
  return (
    <>
      <h4 className="mb-1">Hello, {user.fullName} 👋</h4>
      <p className="text-muted">Book appointments and follow your queue here - no need to call or message.</p>
      <Msg m={payMsg} />
      {due.length > 0 && (
        <div className="card border-warning mb-4"><div className="card-header bg-warning-subtle fw-semibold">💳 Payment due</div><table className="table align-middle mb-0"><tbody>
          {due.map((a) => (
            <tr key={a.id}><td>{niceDate(a.apptDate)}</td><td>{a.doctor.name}</td><td className="fw-bold">₹{a.doctor.fee}</td>
              <td className="text-end"><button className="btn btn-success btn-sm" disabled={payBusy === a.id} onClick={() => pay(a)}>{payBusy === a.id ? "Please wait..." : `Pay ₹${a.doctor.fee}`}</button></td></tr>
          ))}</tbody></table>
          <div className="card-footer small text-muted bg-white">You can also pay at the reception counter (cash).</div></div>
      )}
      <h6 className="mb-2">Today's token</h6>
      {current.length === 0 ? (
        <div className="card card-body mb-3 text-muted">You have no active token today. <Link to="/patient/book">Book an appointment</Link></div>
      ) : current.map((a) => <TrackCard key={a.id} appt={a} />)}
      {upcoming.length > 0 && (<>
        <h6 className="mb-2 mt-4">Upcoming appointments</h6>
        <div className="card"><table className="table mb-0"><tbody>
          {upcoming.map((a) => <tr key={a.id}><td>{niceDate(a.apptDate)} at {hhmm(a.slotTime)}</td><td>{a.doctor.name}</td><td>Token {a.tokenNo}</td></tr>)}
        </tbody></table></div>
      </>)}
    </>
  );
}

// ---------- PATIENT: book an appointment (free - the fee is paid after the consultation) ----------
export function PatientBook() {
  const docs = useLoad(() => api.get("/doctors"));
  const [f, setF] = useState({ doctorId: "", date: todayStr(), slot: "" });
  const slots = useLoad(() => (f.doctorId ? api.get(`/doctors/${f.doctorId}/slots`, { params: { date: f.date } }) : Promise.resolve({ data: [] })), [f.doctorId, f.date]);
  const [msg, setMsg] = useState(null);
  const doc = (docs.data || []).find((d) => String(d.id) === String(f.doctorId));

  const submit = async (e) => {
    e.preventDefault();
    try {
      const r = await api.post("/me/appointments", { doctorId: Number(f.doctorId), date: f.date, slot: f.slot });
      setMsg({ ok: true, text: `Booked! Your token is ${r.data.tokenNo} - ${niceDate(r.data.apptDate)} at ${hhmm(r.data.slotTime)}.` });
      setF({ ...f, slot: "" });
    } catch (e2) { setMsg({ ok: false, text: errMsg(e2) }); }
    slots.reload();
  };

  return (
    <>
      <h4 className="mb-3">Book Appointment</h4>
      <Msg m={msg} />
      <form className="card card-body" onSubmit={submit}>
        <div className="row g-2">
          <div className="col-md-6"><label className="small text-muted">1. Doctor</label>
            <select className="form-select" required value={f.doctorId} onChange={(e) => setF({ ...f, doctorId: e.target.value, slot: "" })}>
              <option value="">Select doctor</option>
              {(docs.data || []).filter((d) => d.available).map((d) => <option key={d.id} value={d.id}>{d.name} - {d.specialization} ({d.fee > 0 ? "₹" + d.fee : "Free"})</option>)}
            </select></div>
          <div className="col-md-6"><label className="small text-muted">2. Date</label>
            <input type="date" className="form-control" min={todayStr()} max={plusDays(60)} required value={f.date} onChange={(e) => setF({ ...f, date: e.target.value, slot: "" })} /></div>
        </div>
        {doc && <div className="small text-muted mt-2">{doc.name} sits {doc.availableDays} - {hhmm(doc.startTime)} to {hhmm(doc.endTime)}</div>}
        {doc && doc.fee > 0 && <div className="small text-muted">Consultation fee ₹{doc.fee} - <b>pay after your visit</b> (online or at the counter).</div>}
        {f.doctorId && (
          <div className="mt-3"><label className="small text-muted d-block">3. Choose a free time slot</label>
            {!slots.data ? <Spin /> : slots.data.length === 0 && <span className="text-muted">No free slots on this date - try another day.</span>}
            {(slots.data || []).map((s) => <button type="button" key={s} className={`btn btn-sm me-1 mb-1 ${f.slot === s ? "btn-primary" : "btn-outline-primary"}`} onClick={() => setF({ ...f, slot: s })}>{s}</button>)}
          </div>
        )}
        <div className="mt-3"><button className="btn btn-primary" disabled={!f.slot}>Confirm booking</button></div>
      </form>
    </>
  );
}

// ---------- PATIENT: my appointments (history + cancel) ----------
export function MyAppointments({ user }) {
  const { data, err, reload } = useLoad(() => api.get("/me/appointments"), [], 10000);
  const [msg, run] = useAct(reload);
  const [payMsg, pay, payBusy] = usePay(user, reload);
  return (
    <>
      <h4 className="mb-3">My Appointments</h4>
      <Msg m={msg} />
      <Msg m={payMsg} />
      {err && <div className="alert alert-danger">{err}</div>}
      {!data ? <Spin /> : (
        <div className="card"><div className="table-responsive"><table className="table align-middle mb-0">
          <thead><tr><th>Date</th><th>Time</th><th>Doctor</th><th>Token</th><th>Status</th><th>Payment</th><th /></tr></thead>
          <tbody>{data.length === 0 && <tr><td colSpan="7" className="text-center text-muted p-4">No appointments yet</td></tr>}
            {data.map((a) => (
              <tr key={a.id}><td>{niceDate(a.apptDate)}</td><td>{hhmm(a.slotTime)}</td><td>{a.doctor.name}</td><td className="fw-bold">{a.tokenNo}</td><td><Status s={a.status} /></td><td><PayBadge a={a} /></td>
                <td className="text-nowrap">
                  {a.status !== "CANCELLED" && a.status !== "SKIPPED" && a.paidAmount == null && a.doctor.fee > 0 && <button className="btn btn-sm btn-success me-1" disabled={payBusy === a.id} onClick={() => pay(a)}>{payBusy === a.id ? "Please wait..." : `Pay ₹${a.doctor.fee}`}</button>}
                  {a.status === "BOOKED" && a.paidAmount == null && <button className="btn btn-sm btn-outline-danger" onClick={() => run(() => api.post(`/me/appointments/${a.id}/cancel`), "Appointment cancelled", "Cancel this appointment?")}>Cancel</button>}</td></tr>
            ))}</tbody>
        </table></div></div>
      )}
    </>
  );
}

// ---------- PATIENT: notifications (queue alerts shown on the website) ----------
export function PatientNotifications() {
  const { data, err, reload } = useLoad(() => api.get("/me/notifications"), [], 10000);
  const [msg, run] = useAct(() => { reload(); window.dispatchEvent(new Event("notif-refresh")); });
  if (err) return <div className="alert alert-danger">{err}</div>;
  if (!data) return <Spin />;
  return (
    <>
      <div className="d-flex justify-content-between align-items-center mb-3">
        <h4 className="mb-0">Notifications</h4>
        <button className="btn btn-sm btn-outline-primary" disabled={data.unread === 0} onClick={() => run(() => api.post("/me/notifications/read"), "All marked as read")}>Mark all as read</button>
      </div>
      <Msg m={msg} />
      <div className="card">
        {data.items.length === 0 && <div className="text-center text-muted p-4">No notifications yet</div>}
        {data.items.map((n) => (
          <div key={n.id} className={`p-3 border-bottom ${n.seen ? "" : "bg-light fw-semibold"}`}>
            <div>{n.body}</div>
            <div className="small text-muted fw-normal">{n.createdAt.replace("T", " ").slice(0, 16)}</div>
          </div>
        ))}
      </div>
    </>
  );
}
