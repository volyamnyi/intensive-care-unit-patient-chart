/**
 * Build-time feature constants injected by Vite from the exact git provenance
 * (see vite.config.ts). They are compile-time values: a browser, URL parameter,
 * local storage or a single environment variable cannot change them.
 */
export const EQUIPMENT_ENABLED = __EQUIPMENT_ENABLED__;
export const EQUIPMENT_BUILD_SHA = __EQUIPMENT_BUILD_SHA__;

/** A UI capability is available only when the build gate is ON and the user has the permission. */
export function equipmentAccess(hasPermission: boolean): boolean {
  return EQUIPMENT_ENABLED && hasPermission;
}