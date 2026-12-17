/** 安装 / 升级向导相关类型（与后端 /api/setup/* 返回结构对应） */

export type SetupPhase =
  | 'INSTALL'
  | 'UPGRADE'
  | 'READY'
  | 'DATABASE_UNAVAILABLE'
  | 'INCOMPATIBLE';

export interface SetupDatabaseTypeOption {
  type: string;
  label: string;
  defaultPort: number;
  supported: boolean;
  driverClassName: string;
  jdbcUrlExample: string;
}

export interface SetupDatabaseInfo {
  type: string;
  label: string;
  jdbcUrl: string;
  username: string;
  schema: string;
  source: string;
  passwordConfigured: boolean;
  driverClassName: string;
}

export interface SetupMigrationInfo {
  version: number;
  description: string;
}

export interface SetupStatus {
  phase: SetupPhase;
  appVersion: string;
  currentSchemaVersion: number;
  installedSchemaVersion?: number | null;
  databaseReachable: boolean;
  schemaInitialized: boolean;
  message?: string | null;
  database: SetupDatabaseInfo;
  databaseTypes: SetupDatabaseTypeOption[];
  pendingMigrations: SetupMigrationInfo[];
}

export interface SetupDatabaseRequest {
  dbType: string;
  jdbcUrl: string;
  username: string;
  password: string;
}

export interface SetupInstallRequest extends SetupDatabaseRequest {
  adminUsername: string;
  adminEmail: string;
  adminPassword: string;
}

export interface SetupDatabaseTestResult {
  ok: boolean;
  message: string;
  productName?: string;
  productVersion?: string;
}

export interface SetupUpgradeResult {
  schemaVersion: number;
  appVersion: string;
  appliedMigrations: SetupMigrationInfo[];
}
