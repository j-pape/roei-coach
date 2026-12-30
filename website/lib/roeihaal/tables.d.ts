export interface TableRow { id: string; on: boolean; cells: string[] }
export function tableRows(strings: object, boat: string, mode: string, cat: string, rec: string, m?: number): { catchRows: TableRow[]; recoveryRows: TableRow[] }
