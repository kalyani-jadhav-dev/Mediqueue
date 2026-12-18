import { Link } from "react-router-dom";
import { Brand } from "./Logo";

const STATS = [
  { n: "60 sec", label: "to book a token, no counter queue" },
  { n: "Live", label: "position and wait time, refreshed every 5s" },
  { n: "₹0", label: "upfront — pay before or after your visit" },
];

const STEPS = [
  { n: "1", title: "Book in under a minute", body: "Pick a doctor, a date, and a free slot. No phone calls, no standing at the counter to get a token." },
  { n: "2", title: "Watch your token live", body: "See exactly how many patients are ahead of you and your estimated wait, refreshed every few seconds." },
  { n: "3", title: "Pay whenever you like", body: "Pay the consultation fee online by UPI, card or netbanking right after booking, or wait and pay at the counter after your visit. Your choice." },
];

// Small monoline icons, one per role — kept simple so they read at 20px.
const Icon = {
  patient: (
    <svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.6" strokeLinecap="round" strokeLinejoin="round"><rect x="7" y="2" width="10" height="20" rx="2.3" /><line x1="11" y1="18" x2="13" y2="18" /></svg>
  ),
  reception: (
    <svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.6" strokeLinecap="round" strokeLinejoin="round"><path d="M4 12a8 8 0 0 1 16 0" /><path d="M2 19h20" /><path d="M4 19v-4a1 1 0 0 1 1-1h1a1 1 0 0 1 1 1v4" /><path d="M17 19v-4a1 1 0 0 1 1-1h1a1 1 0 0 1 1 1v4" /><line x1="12" y1="8" x2="12" y2="6" /></svg>
  ),
  doctor: (
    <svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.6" strokeLinecap="round" strokeLinejoin="round"><path d="M6 3v7a5 5 0 0 0 10 0V3" /><path d="M6 6H4" /><path d="M16 6h2" /><circle cx="19" cy="15" r="2.6" /><path d="M16 10v3a3 3 0 0 0 1 2.2" /></svg>
  ),
  admin: (
    <svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.6" strokeLinecap="round" strokeLinejoin="round"><path d="M4 19V10" /><path d="M12 19V5" /><path d="M20 19v-7" /><path d="M2 19h20" /></svg>
  ),
};

const ROLES = [
  { key: "patient", role: "Patient", body: "Book, track your token, and pay — all from one account, no app to install.", stat: "3 taps to book" },
  { key: "reception", role: "Receptionist", body: "Register walk-ins, mark patients as arrived, and record cash payments.", stat: "Walk-ins welcome" },
  { key: "doctor", role: "Doctor", body: "Call the next patient, skip, reinsert, or flag an emergency — one tap each.", stat: "One queue, one screen" },
  { key: "admin", role: "Admin", body: "See every doctor's queue, today's revenue, and payment status in one place.", stat: "Live, always" },
];

export default function Landing() {
  return (
    <div className="landing">
      <header className="landing-nav">
        <Brand size={30} />
        <nav className="d-flex align-items-center gap-2">
          <Link to="/login" className="landing-navlink">Staff sign in</Link>
          <Link to="/login?mode=register" className="landing-btn-primary">Get my token</Link>
        </nav>
      </header>

      <section className="landing-hero">
        <div className="landing-hero-copy">
          <h1>No more standing in line for your token.</h1>
          <p>Smart OPD lets you book an appointment, watch your token move in real time, and pay whenever you like — right after booking or after your visit — straight from your phone.</p>
          <div className="d-flex flex-wrap gap-2 mt-3">
            <Link to="/login?mode=register" className="landing-btn-primary landing-btn-lg">Get my token</Link>
            <Link to="/login" className="landing-btn-ghost landing-btn-lg">I already have an account</Link>
          </div>
        </div>
        <div className="landing-board" aria-hidden="true">
          <span className="landing-board-live">Live</span>
          <div className="landing-board-row"><span className="landing-live-dot" /> Now serving</div>
          <div className="landing-board-number">014</div>
          <div className="landing-board-doctor">Dr. Mehta · General OPD</div>
          <div className="landing-board-next">
            <span>Next</span>
            <b>015</b><b>016</b><b>017</b>
          </div>
        </div>
      </section>

      <div className="landing-stats">
        {STATS.map((s) => (
          <div className="landing-stat" key={s.label}>
            <div className="landing-stat-n">{s.n}</div>
            <div className="landing-stat-label">{s.label}</div>
          </div>
        ))}
      </div>

      <section className="landing-steps">
        <h2>How it works</h2>
        <div className="landing-steps-grid">
          {STEPS.map((s) => (
            <div className="landing-step" key={s.n}>
              <div className="landing-step-n">{s.n}</div>
              <h3>{s.title}</h3>
              <p>{s.body}</p>
            </div>
          ))}
        </div>
      </section>

      <section className="landing-roles">
        <h2>Built for everyone at the clinic</h2>
        <div className="landing-roles-list">
          {ROLES.map((r) => (
            <div className="landing-role-row" key={r.role}>
              <div className="landing-role-icon">{Icon[r.key]}</div>
              <div className="landing-role-name">{r.role}</div>
              <div className="landing-role-body">{r.body}</div>
              <div className="landing-role-stat">{r.stat}</div>
            </div>
          ))}
        </div>
      </section>

      <section className="landing-pay">
        <div>
          <h2>Online payments, handled safely</h2>
          <p>Pay the consultation fee by UPI, card or netbanking as soon as you book, or any time after — before or after your visit, whichever suits you — verified through Razorpay before it's ever marked paid. Prefer the counter? Pay cash there instead.</p>
        </div>
      </section>

      <footer className="landing-footer">
        <Brand size={22} />
        <span className="landing-footer-copy">© {new Date().getFullYear()} Smart OPD</span>
        <div className="d-flex gap-3">
          <Link to="/login?mode=register">Patient registration</Link>
          <Link to="/login">Staff sign in</Link>
        </div>
      </footer>
    </div>
  );
}
