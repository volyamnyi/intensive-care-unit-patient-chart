/**
 * Exact SVG background copied from the reference Lovable
 * `section.measure-sheet-third` (335×260). The five measurement fields are
 * rendered on top by MeasurementForms; this component only draws the frame,
 * contour, measurement lines and arrowheads. It is not a static screenshot.
 */
export function UpperLimbStumpDiagram({ className }: { className?: string }) {
  return (
    <svg
      width="335"
      height="260"
      viewBox="0 0 335 260"
      aria-hidden="true"
      className={className}
      style={{ color: 'oklch(0.32 0.008 260)', display: 'block', width: '100%', height: '100%' }}
    >
      <g fill="none" stroke="currentColor" strokeWidth="1.8">
        <path d="M3.5 256.5V5H327.5V256.5H3.5M3.5 12H327.5M3.5 255H327.5" />
        <path d="M141 43H290M37 114.5H111M37 233H290" />
        <path d="M119 114.5H183M117 167H183M126 220H176" strokeDasharray="8 6" strokeWidth="2.25" />
        <path d="M63 118V231M271 45V231" />
        <path d="M63 5C79 18 103 23 122 33C151 47 162 62 164 88C166 105 164 116 162 126C161 132 166 143 167 157C170 184 166 211 157 225C151 235 139 236 131 229C121 220 119 205 119 187C119 178 118 171 117 167C109 149 104 132 104 115M104 148C101 168 99 190 95 209C91 225 90 241 90 256" />
      </g>
      <g fill="currentColor">
        <path d="M63 116L58 126L61.5 124.5L63 121L64.5 124.5L68 126Z" />
        <path d="M63 233L58 223L61.5 224.5L63 228L64.5 224.5L68 223Z" />
        <path d="M271 43L266 53L269.5 51.5L271 48L272.5 51.5L276 53Z" />
        <path d="M271 233L266 223L269.5 224.5L271 228L272.5 224.5L276 223Z" />
      </g>
    </svg>
  );
}