// Smart OPD mark: a medical cross on a rounded tile, with a small amber dot
// standing for the live queue status shown throughout the app.
export default function Logo({ size = 28 }) {
  return (
    <svg
      width={size}
      height={size}
      viewBox="0 0 40 40"
      xmlns="http://www.w3.org/2000/svg"
      aria-hidden="true"
      focusable="false"
    >
      <rect width="40" height="40" rx="11" fill="#0F1E33" />
      <rect x="17" y="8" width="6" height="24" rx="3" fill="#F6F7F5" />
      <rect x="8" y="17" width="24" height="6" rx="3" fill="#F6F7F5" />
      <circle cx="30.5" cy="30.5" r="4.5" fill="#FF8A33" />
    </svg>
  );
}

export function Brand({ size = 28 }) {
  return (
    <span className="brand-lockup">
      <Logo size={size} />
      <span className="brand-word">Smart OPD</span>
    </span>
  );
}
