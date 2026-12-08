// DESIGN.md pattern h: dates are written out; times are absolute local time with seconds and zone.
// DR-17: "local" is the organization's time zone (GET /api/me organization.timeZone), the same for everyone in it,
// whatever the browser's zone. Instants from the API are formatted in that zone; a plain date (YYYY-MM-DD, such as a
// packet's as-of date) is already the organization's calendar day and is shown as it is, never shifted by a zone.
// Without an organization zone (a platform admin, or an older server) times follow the browser's zone.

let displayZone: string | undefined;

/** Sets the zone every time is shown in: the signed-in user's organization zone, or undefined for the browser's. */
export function setDisplayZone(zone: string | undefined) {
  displayZone = zone || undefined;
}

export const getDisplayZone = () => displayZone;

const OPTIONS = {
  date: { month: "short", day: "numeric", year: "numeric" },
  time: { hour: "numeric", minute: "2-digit" },
  timeSeconds: { hour: "numeric", minute: "2-digit", second: "2-digit", timeZoneName: "short" },
  dateTime: { month: "short", day: "numeric", year: "numeric", hour: "numeric", minute: "2-digit", second: "2-digit", timeZoneName: "short" },
} satisfies Record<string, Intl.DateTimeFormatOptions>;

const cache = new Map<string, Intl.DateTimeFormat>();

function formatter(kind: keyof typeof OPTIONS, timeZone: string | undefined) {
  const key = `${kind}|${timeZone ?? ""}`;
  let f = cache.get(key);
  if (!f) {
    try {
      f = new Intl.DateTimeFormat("en-US", { ...OPTIONS[kind], timeZone });
    } catch {
      // A zone this browser doesn't know: its own zone rather than no date at all.
      f = new Intl.DateTimeFormat("en-US", OPTIONS[kind]);
    }
    cache.set(key, f);
  }
  return f;
}

const PLAIN_DATE = /^\d{4}-\d{2}-\d{2}$/;

/** A plain date as written ("Mar 7, 2026"); an instant as its date in the organization's zone. */
export const formatDate = (iso: string) =>
  PLAIN_DATE.test(iso) ? formatter("date", "UTC").format(new Date(`${iso}T00:00:00Z`)) : formatter("date", displayZone).format(new Date(iso));
export const formatTime = (iso: string) => formatter("time", displayZone).format(new Date(iso));
/** Time with seconds and zone, for rows under a day heading (DESIGN.md pattern e). */
export const formatTimeSeconds = (iso: string) => formatter("timeSeconds", displayZone).format(new Date(iso));
export const formatDateTime = (iso: string) => formatter("dateTime", displayZone).format(new Date(iso));

export function waitingFor(iso: string, now = Date.now()) {
  const min = Math.max(0, Math.round((now - Date.parse(iso)) / 60_000));
  if (min < 60) return `Waiting ${min} min`;
  const h = Math.floor(min / 60);
  return h < 24 ? `Waiting ${h} h` : `Waiting ${Math.floor(h / 24)} d`;
}

export function fileSize(bytes: number) {
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${Math.round(bytes / 1024)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}

export const plural = (n: number, one: string, many = `${one}s`) => `${n} ${n === 1 ? one : many}`;
