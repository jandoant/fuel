// JSON shapes the Kotlin engine returns (engine/src/commonMain/.../Views.kt and Insights.kt). Dates are ISO strings.

export interface Numbers { kcal: number; p: number; f: number; c: number; fib: number }
export interface Range { min: number; max: number | null; text: string }
export interface Zone { low: number; high: number; target: number }
export interface Targets { protein: Range; fat: Range; fiber: Range }

export type Tone = "ok" | "warning" | "danger" | "none";
export interface Status { kind: "fits" | "short" | "over" | "eatenOver" | "none"; amount: number | null; tone: Tone; short: string }
export interface Line { eaten: number; planned: number; stillPlanned: number; range: Range | null; status: Status }
export interface CalorieLine {
  eaten: number; planned: number; stillPlanned: number; zone: Zone | null; status: Status;
  text: string; planDay: string; headline: number | null; overGoal: boolean;
}
export interface Summary { calories: CalorieLine; protein: Line; fat: Line; carbs: Line; fiber: Line }

export interface Unit {
  id: string; name: string; shortName: string; grams: number; step: number; min: number; max: number | null;
  isDefault: boolean; isGrams: boolean; source: "BUILT_IN" | "OPEN_FOOD_FACTS" | "USER" | "REFERENCE";
}
export interface Portion {
  id: string; foodId: string; name: string; brand: string | null; unitId: string; amount: number; amountText: string;
  label: string; gramsHint: string; grams: number; numbers: Numbers; hasEnergy: boolean; units: Unit[];
}
export interface Entry {
  id: string; date: string; slotId: string; kind: "SINGLE" | "RECIPE"; title: string; name: string; templateId: string | null;
  eaten: boolean; estimate: boolean; edited: boolean; amountText: string; numbers: Numbers; missingValues: boolean; portions: Portion[];
}
export interface Slot { id: string; name: string; order: number; enabled: boolean; isExtra: boolean }
export interface Section { slot: Slot; entries: Entry[]; kcal: number; complete: boolean; estimate: boolean }
export interface MicroRow { key: string; name: string; value: number; reference: number; unit: string; isLimit: boolean; low: boolean; over: boolean; ratio: number }
export interface Micros { scope: string; scopeLabel: string; summary: string; lowCount: number; overCount: number; limits: MicroRow[]; vitamins: MicroRow[]; coverage: string }
export interface Day {
  date: string; isToday: boolean; isPast: boolean; sections: Section[]; summary: Summary; micros: Micros;
  hasEstimates: boolean; eatenHasEstimates: boolean; zone: Zone | null; targets: Targets | null; trendKg: number | null;
}

export interface Food {
  id: string; name: string; brand: string | null; displayName: string; barcode: string | null; source: "OPEN_FOOD_FACTS" | "CUSTOM" | "BUILT_IN";
  sourceLabel: string; favourite: boolean; hidden: boolean; editedByYou: boolean; createdByYou: boolean; hasEnergy: boolean;
  missing: string[]; per100: Numbers; defaultUnitId: string; defaultAmount: number; defaultLabel: string; defaultNumbers: Numbers; units: Unit[];
  issues: string[]; macroKcal: number | null;
  /** VERIFIED badge: a built-in basic food with curated (USDA) values, or a food the user verified. */
  trusted: boolean;
  /** The user checked the values and marked the food as verified (decision #63). */
  verified: boolean;
}
export interface NutrientRow { key: string; label: string; unit: string; per100: number | null; perServing: number | null; overridden: boolean; indent: boolean }
export interface FoodDetail {
  food: Food; nutrients: NutrientRow[]; servingLabel: string; servingGrams: number; usedInEntries: number; usedInRecipes: number;
  sourceValues: Record<string, number>; values: Record<string, number>;
  /** Where a built-in food's values come from. */
  sourceNote: string | null;
}
export interface Recipe {
  id: string; name: string; tags: string[]; favourite: boolean; usage: number; numbers: Numbers; ingredientCount: number;
  ingredients: Portion[]; missingValues: boolean;
}
export interface ListItem {
  kind: "food" | "recipe"; id: string; name: string; brand: string | null; favourite: boolean; amountLabel: string;
  numbers: Numbers; hasEnergy: boolean; unitId: string | null; amount: number | null; ingredientCount: number; custom: boolean;
  /** "Verified" badge (built-in or verified by the user), ranked ahead of unverified foods and Open Food Facts. */
  trusted: boolean;
  /** The user marked this food as verified themselves (decision #63). */
  verified: boolean;
}
export interface AmountInfo { amount: number; text: string; label: string; gramsHint: string; grams: number; canInc: boolean; canDec: boolean; numbers: Numbers | null }
export interface AmountResult { valid: boolean; unitId: string; info: AmountInfo }

export interface CalendarDay { date: string; planned: Numbers | null; eaten: Numbers | null; zone: Zone | null; state: "fits" | "off" | "planned" | "none"; tone: Tone; estimate: boolean }

export interface Rate { pctPerWeek: number; status: "ON_TRACK" | "FASTER_THAN_GOAL" | "SLOWER_THAN_GOAL" | "LOSING" | "GAINING"; fastLossWarning: boolean }
export interface Balance { kcalPerDay: number; low: number; high: number; label: "DEFICIT" | "MAINTENANCE" | "SURPLUS"; kgPerWeek: number; weighIns: number }
export interface Phase { id: string; name: string; start: string; end: string | null; startingMaintenance: number; scaleHistoryOnly: boolean }
export interface Energy {
  today: string; maintenance: number; maintenanceSd: number; startingMaintenance: number;
  series: { date: string; kcal: number; sd: number; target: number | null; low: number | null; high: number | null }[];
  zone: Zone | null; targets: Targets | null; indicativeCarbs: Range | null;
  goalLow: number; goalHigh: number; goalKgLow: number | null; goalKgHigh: number | null; presets: { low: number; high: number; label: string }[];
  trendKg: number | null; referenceKg: number | null; rate: Rate | null; balance: Balance | null;
  nextCheckIn: string; weekType: "A" | "B"; targetHeld: boolean; phase: Phase; virtualPhase: boolean;
  garminEnabled: boolean; garmin: { weeks: number; factor: number; factorLow: number; factorHigh: number; intercept: number; totalRatio: number } | null;
  garminDays: number; lastCheckIn: string | null; hasWeighIns: boolean;
}
export interface TrendPoint { date: string; weight: number; trend: number }
export interface BandPoint { date: string; value: number; trend: number; band: number }
export interface Measurement { time: number; date: string; type: "WEIGHT" | "BODY_FAT" | "LEAN_MASS"; value: number; origin: string }
export interface Body {
  from: string; to: string; trendKg: number | null; points: TrendPoint[]; changeKg: number | null; balance: Balance | null;
  fat: BandPoint[]; lean: BandPoint[]; fatNow: number | null; leanNow: number | null; fatChange: number | null; leanChange: number | null;
  recent: Measurement[]; firstDate: string | null;
}
export interface Bucket { start: string; value: number | null; days: number }
export interface Trends {
  from: string; to: string; bucket: "DAY" | "WEEK" | "MONTH"; intake: Bucket[]; targets: Bucket[]; weight: TrendPoint[];
  avgIntake: number | null; avgTarget: number | null; weightChange: number | null; fiber: Bucket[]; fiberMin: number;
  fiberAvg: number | null; fiberHits: number; fiberWithData: number; micros: Micros | null; loggedDays: number;
}
export interface NutrientWeek { nutrient: "CALORIES" | "PROTEIN" | "FAT" | "CARBS" | "FIBER"; daily: number[]; actualAvg: number | null; plannedAvg: number | null; bandLow: number | null; bandHigh: number | null; daysInRange: number; loggedDays: number }
export interface CheckIn {
  kind: "CYCLE" | "REVIEW"; date: string; windowStart: string; windowEnd: string; loggedDays: number; windowDays: number; weighIns: number;
  rate: Rate | null; weightChangeKg: number | null; avgWeightKg: number | null; prevAvgWeightKg: number | null; weeksToGoal: number | null;
  goalWeightKg: number | null; zone: Zone | null; avgIntakeKcal: number | null; aWeekAvgKcal: number | null; bWeekAvgKcal: number | null;
  ateOnTarget: boolean | null; nutrients: NutrientWeek[]; diagnosis: "NOT_ENOUGH_DATA" | "ON_TRACK" | "ESTIMATE_WRONG" | "EXECUTION";
  update: {
    outcome: string; adapted: boolean; priorKcal: number; priorSd: number; posteriorKcal: number; posteriorSd: number; observedKcal: number | null;
    observedSd: number | null; gain: number | null; avgIntakeKcal: number | null; balanceKcal: number | null; kgPerDay: number | null;
    evidence: string | null; longestGap: number; estimateSdKcal: number;
  } | null;
  target: { before: Zone | null; after: Zone | null; weightKg: number | null; macrosAfter: Targets | null; capped: boolean } | null;
  goalDeltaLow: number | null; goalDeltaHigh: number | null; forecastExpected: number | null; forecastActual: number | null;
  forecastHit: boolean | null; nextForecastKg: number | null; steering: { checkIn: string; observed: number | null; estimate: number; sd: number }[];
  review: { topic: "CALORIES" | "RATE" | "PROTEIN" | "FAT" | "FIBER"; ok: boolean; value: number | null; daysInRange: number; loggedDays: number }[];
  nextCheckIn: string; fatMassChange: number | null; leanMassChange: number | null; compositionWeeks: number | null; estimateDays: number;
  goalLow: number; goalHigh: number; windowWeekType: "A" | "B"; cycleFirstWeekType: "A" | "B";
}
export interface CheckIns { items: CheckIn[]; nextCheckIn: string; today: string; weekType: "A" | "B"; forecastHits: number; forecastTotal: number }

export type Sex = "MALE" | "FEMALE";
export type Activity = "SEDENTARY" | "LIGHT" | "MODERATE" | "VERY" | "EXTRA";
export interface Settings {
  goalLowPct: number; goalHighPct: number; goalWeightKg: number | null; referenceWindowDays: number;
  proteinMinGPerKg: number; proteinMaxGPerKg: number; fatMinGPerKg: number; fatMaxGPerKg: number; fiberMinG: number;
  maxChangePerCheckInKcal: number; aWeekMonday: number | null; calorieFloorKcal: number; garminCalibration: boolean; offCountry: string;
  profileSex: Sex | null; birthYear: number | null; heightCm: number | null; aWeekActivity: Activity | null; bWeekActivity: Activity | null;
}
export interface SettingsView {
  settings: Settings; fromServer: boolean; phase: Phase; virtualPhase: boolean; phases: Phase[]; slots: Slot[]; weekType: "A" | "B";
  nextCheckIn: string; trendKg: number | null; referenceKg: number | null; referenceByWindow: Record<string, number | null>;
  zone: Zone | null; targets: Targets | null;
}
export interface Starting {
  methods?: { method: "MIFFLIN_ST_JEOR" | "HARRIS_BENEDICT" | "OWN_DATA"; kcal: number; sd: number }[];
  formulaAverage?: number; suggested?: number; suggestedSd?: number; activityFactor?: number;
  ownKcal: number | null; ownSd: number | null; ownFrom: string | null; ownTo: string | null; weightKg?: number; age?: number; error?: string;
}
export interface OffItem {
  barcode: string; name: string; brand: string | null; hasNutrition: boolean; per100: Numbers; servingGrams: number | null; servingLabel: string | null; cachedId: string | null;
  /** The user's own corrected copy of this product exists (its values are shown). */
  yours: boolean;
  /** Energy, protein, fat and carbs are all known. */
  complete: boolean;
  /** Values that can't be right ("Calories don't match the macros"); empty when they look fine. */
  issues: string[];
  /** Energy computed from the macros (4·P + 4·C + 9·F + 2·fibre). */
  macroKcal: number | null;
  /** Duplicate hits merged into this one. */
  merged: number;
  soldHere: boolean;
}
export interface VoiceItem {
  query: string; amount: number | null; unit: string | null; candidates: Food[]; foodId: string | null; unitId: string | null;
  resolvedAmount: number | null; note: string | null;
}
export interface PortionDraft { foodId: string; unitId: string; amount: number }

export interface Draft { tbl: string; id: string; data: Record<string, unknown> | null }
export interface Change { drafts: Draft[]; id: string | null; ids: string[]; error: string | null }
export interface WireRow { tbl: string; id: string; updatedAt: number; updatedBy: string; deleted: boolean; data: string; seq?: number }
