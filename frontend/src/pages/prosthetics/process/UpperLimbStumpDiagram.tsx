/**
 * Schematic background for the new upper-limb stump panel (TP-UL-01/TP-UL-02,
 * issue #489). The viewBox is the owner's 314×231 crop so the five interactive
 * fields (2 squares + 3 circles) align with the reference: the contour,
 * measurement levels and arrows are drawn here, the inputs are rendered on top
 * by MeasurementForms. It is not a screenshot of `required_example.png`.
 */
export function UpperLimbStumpDiagram({ className }: { className?: string }) {
  return (
    <svg
      viewBox="0 0 314 231"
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
        <path d="M 50 0 C 65 30 95 45 105 65 L 105 200 C 105 220 125 228 140 228 C 155 228 160 215 160 195 L 160 65 C 170 35 190 15 205 0" />

        {/* Three circumference levels from the forearm to the three circles. */}
        <path d="M 160 75 H 170" strokeDasharray="4 3" />
        <path d="M 160 125 H 170" strokeDasharray="4 3" />
        <path d="M 160 175 H 170" strokeDasharray="4 3" />

        {/* Width/height connectors. */}
        <path d="M 75 152 H 105" strokeDasharray="4 3" />
        <path d="M 220 130 H 245" strokeDasharray="4 3" />

        {/* Left vertical measurement line through the forearm-width square. */}
        <path d="M 50 75 V 195" />
        <path d="M 45 81 L 50 73 L 55 81" />
        <path d="M 45 189 L 50 197 L 55 189" />
        <path d="M 50 75 H 105" strokeDasharray="4 3" />
        <path d="M 50 195 H 105" strokeDasharray="4 3" />

        {/* Right vertical measurement line and the top/bottom frame lines. */}
        <path d="M 145 18 H 308" />
        <path d="M 30 195 H 308" />
        <path d="M 308 18 V 195" />
        <path d="M 303 24 L 308 16 L 313 24" />
        <path d="M 303 189 L 308 197 L 313 189" />
      </g>
    </svg>
  );
}