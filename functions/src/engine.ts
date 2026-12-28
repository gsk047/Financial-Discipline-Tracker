export const GRID_SIZE = 100;
export const TOTAL_MULTIPLIER = 5050;
export const MIN_N = 1;
export const MAX_N = 10_000;

export function todayIstDate(nowMs: number = Date.now()): string {
  const istFormatter = new Intl.DateTimeFormat("en-CA", {
    timeZone: "Asia/Kolkata",
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
  });
  return istFormatter.format(new Date(nowMs));
}

export function addDays(dateStr: string, deltaDays: number): string {
  const [y, m, d] = dateStr.split("-").map(Number);
  const dt = new Date(Date.UTC(y, m - 1, d + deltaDays));
  return dt.toISOString().slice(0, 10);
}

export function formatInr(amount: number): string {
  const digits = Math.abs(Math.trunc(amount)).toString();
  if (digits.length <= 3) return `${amount < 0 ? "-" : ""}₹${digits}`;
  const lastThree = digits.slice(-3);
  const rest = digits.slice(0, -3).replace(/\B(?=(\d{2})+(?!\d))/g, ",");
  return `${amount < 0 ? "-" : ""}₹${rest},${lastThree}`;
}

export interface GridData {
  n: number;
  status: "ACTIVE" | "COMPLETED" | "DISCARDED";
  startDate: string;
  struck: Record<string, string>;
  lastStrikeDate?: string | null;
  awaitingRestart: boolean;
}

export interface MissEvaluation {
  wasReset: boolean;
  shouldNotify: boolean;
  missedDate?: string;
  cellsLost: number;
  amountLost: number;
  nextGrid: GridData;
}

export function evaluateMissedDay(grid: GridData, todayIst: string): MissEvaluation {
  if (grid.status !== "ACTIVE") {
    return { wasReset: false, shouldNotify: false, cellsLost: 0, amountLost: 0, nextGrid: grid };
  }
  const yesterday = addDays(todayIst, -1);
  const coveredThrough = grid.lastStrikeDate ?? addDays(grid.startDate, -1);
  if (coveredThrough >= yesterday) {
    return { wasReset: false, shouldNotify: false, cellsLost: 0, amountLost: 0, nextGrid: grid };
  }

  const struckKeys = Object.keys(grid.struck || {});
  if (grid.awaitingRestart && struckKeys.length === 0) {
    const updated = grid.startDate === todayIst ? grid : { ...grid, startDate: todayIst };
    return {
      wasReset: grid.startDate !== todayIst,
      shouldNotify: false,
      cellsLost: 0,
      amountLost: 0,
      nextGrid: updated,
    };
  }

  const amountLost = struckKeys.reduce((sum, key) => {
    const k = Number(key);
    return sum + (k >= 1 && k <= 100 ? k * grid.n : 0);
  }, 0);

  return {
    wasReset: true,
    shouldNotify: true,
    missedDate: yesterday,
    cellsLost: struckKeys.length,
    amountLost,
    nextGrid: {
      ...grid,
      struck: {},
      lastStrikeDate: null,
      startDate: todayIst,
      awaitingRestart: true,
    },
  };
}

export function renderTemplate(
  tpl: string,
  params: { name: string; missedDate: string; cellsLost: number; amountLost: number; n: number }
): string {
  return tpl
    .replaceAll("{name}", params.name || "Saver")
    .replaceAll("{missed_date}", params.missedDate)
    .replaceAll("{cells_lost}", String(params.cellsLost))
    .replaceAll("{amount_lost}", formatInr(params.amountLost))
    .replaceAll("{n}", String(params.n));
}
