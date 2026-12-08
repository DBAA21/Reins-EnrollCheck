import { afterEach, describe, expect, it } from "vitest";
import { formatDate, formatDateTime, formatTimeSeconds, getDisplayZone, setDisplayZone } from "./format";

// DR-17 (line S): the same event shows each organization's local time; a plain date is never shifted by a zone.
// 2026-03-08T06:30:00Z is 1:30 AM on Mar 8 in New York (EST) and 10:30 PM on Mar 7 in Los Angeles (PST).
const EVENT = "2026-03-08T06:30:00Z";

afterEach(() => setDisplayZone(undefined));

describe("times in the organization's zone", () => {
  it("shows the same event as New York and Los Angeles local time", () => {
    setDisplayZone("America/New_York");
    expect(formatDateTime(EVENT)).toBe(`Mar 8, 2026, 1:30:00${sep()}AM EST`);
    expect(formatTimeSeconds(EVENT)).toBe(`1:30:00${sep()}AM EST`);
    setDisplayZone("America/Los_Angeles");
    expect(formatDateTime(EVENT)).toBe(`Mar 7, 2026, 10:30:00${sep()}PM PST`);
    expect(formatTimeSeconds(EVENT)).toBe(`10:30:00${sep()}PM PST`);
  });

  it("groups audit events under the organization's day", () => {
    // AuditTimeline groups rows by formatDate(timestamp): the day heading is the organization's day.
    setDisplayZone("America/New_York");
    expect(formatDate(EVENT)).toBe("Mar 8, 2026");
    setDisplayZone("America/Los_Angeles");
    expect(formatDate(EVENT)).toBe("Mar 7, 2026");
  });

  it("follows daylight saving time in the zone", () => {
    setDisplayZone("America/New_York");
    expect(formatTimeSeconds("2026-03-08T07:00:00Z")).toBe(`3:00:00${sep()}AM EDT`);
    expect(formatTimeSeconds("2026-11-01T05:30:00Z")).toBe(`1:30:00${sep()}AM EDT`);
    expect(formatTimeSeconds("2026-11-01T06:30:00Z")).toBe(`1:30:00${sep()}AM EST`);
  });

  it("falls back to the browser's zone without an organization zone", () => {
    setDisplayZone(undefined);
    expect(getDisplayZone()).toBeUndefined();
    setDisplayZone("");
    expect(getDisplayZone()).toBeUndefined();
    expect(formatDateTime(EVENT)).toBe(new Intl.DateTimeFormat("en-US", {
      month: "short", day: "numeric", year: "numeric", hour: "numeric", minute: "2-digit", second: "2-digit", timeZoneName: "short",
    }).format(new Date(EVENT)));
  });
});

describe("plain dates", () => {
  it("shows an as-of date as written, in any zone", () => {
    for (const zone of ["Pacific/Kiritimati", "Pacific/Pago_Pago", "America/Los_Angeles", "UTC", undefined]) {
      setDisplayZone(zone);
      expect(formatDate("2026-03-07")).toBe("Mar 7, 2026");
      expect(formatDate("2026-01-01")).toBe("Jan 1, 2026");
    }
  });
});

/** The space before AM/PM: ICU writes a narrow no-break space in recent versions, a plain space in older ones. */
function sep() {
  const sample = new Intl.DateTimeFormat("en-US", { hour: "numeric", timeZone: "UTC" }).format(new Date(0));
  return sample.includes("\u202f") ? "\u202f" : " ";
}
