// The Kotlin/Wasm engine's exports (engine/src/wasmJsMain/.../Exports.kt).
declare module "fuel-engine" {
  export function fuelApply(rowsJson: string): string;
  export function fuelReset(): string;
  export function fuelSetToday(date: string): string;
  export function fuelQuery(name: string, argsJson: string): string;
  export function fuelMutate(name: string, argsJson: string, now: number): string;
  export function fuelParseBackup(text: string, deviceId: string): string;
}
