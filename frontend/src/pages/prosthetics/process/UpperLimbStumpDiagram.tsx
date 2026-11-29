/**
 * Schematic background for the new upper-limb stump panel (TP-UL-01/TP-UL-02,
 * issue #489). The viewBox is the owner's 400×310 crop so the five interactive
 * fields (2 squares + 3 circles) align with the reference: the contour,
 * measurement levels and arrows are drawn here, the inputs are rendered on top
 * by MeasurementForms. It is not a screenshot of `required_example.png`.
 */
export function UpperLimbStumpDiagram({ className }: { className?: string }) {
  return (
    <svg
      viewBox="0 0 400 310"
      role="img"
      aria-label="Схема вимірювань кукси передпліччя"
      className={className}
    >
      <g
        fill="none"
        stroke="currentColor"
        strokeWidth="1"
        strokeLinecap="round"
        strokeLinejoin="round"
      >
        {/* Residual limb contour: broad shoulder at the top, narrow forearm below. */}
        <path d="M 35 0 C 55 35 100 55 120 85 L 120 250 C 120 280 140 295 160 295 C 180 295 195 280 195 250 L 195 85 C 205 50 215 20 220 0" />

        {/* Three circumference levels through the circles. */}
        <path d="M 85 120 H 225" strokeDasharray="5 4" />
        <path d="M 120 185 H 225" strokeDasharray="5 4" />
        <path d="M 120 245 H 225" strokeDasharray="5 4" />

        {/* Left vertical measurement line through the forearm-width square. */}
        <path d="M 85 120 V 275" />
        <path d="M 80 126 L 85 118 L 90 126" />
        <path d="M 80 269 L 85 277 L 90 269" />

        {/* Right vertical measurement line and the top/bottom frame lines. */}
        <path d="M 180 45 H 380" />
        <path d="M 50 275 H 380" />
        <path d="M 380 45 V 275" />
        <path d="M 375 51 L 380 43 L 385 51" />
        <path d="M 375 269 L 380 277 L 385 269" />
      </g>
    </svg>
  );
}