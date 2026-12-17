import { useCallback, useEffect, useMemo, useState, type FormEvent, type ReactNode } from 'react';
import { useNavigate } from 'react-router-dom';
import {
  AlertTriangle,
  ArrowRight,
  CheckCircle2,
  Database,
  Loader2,
  Lock,
  RefreshCw,
  ShieldCheck,
} from 'lucide-react';
import { Alert, Button, Field, Input, Select } from '../components/admin/ui';
import * as api from '../services/api';
import { useAuthStore } from '../stores/authStore';
import type {
  SetupDatabaseTestResult,
  SetupMigrationInfo,
  SetupStatus,
  SetupUpgradeResult,
} from '../types/setup';

type InstallStep = 0 | 1 | 2;

function Spinner({ size = 16 }: { size?: number }) {
  return <Loader2 size={size} className="animate-spin" />;
}

function sourceLabel(source: string) {
  if (source === 'config-file') return '安装向导保存的配置文件';
  return '环境变量 / 默认配置';
}

function phaseTitle(phase: SetupStatus['phase']) {
  switch (phase) {
    case 'INSTALL': return '首次安装';
    case 'UPGRADE': return '数据库升级';
    case 'READY': return '系统已就绪';
    case 'DATABASE_UNAVAILABLE': return '数据库不可用';
    case 'INCOMPATIBLE': return '版本不兼容';
  }
}

function InfoRow({ label, children }: { label: string; children: ReactNode }) {
  return (
    <div className="flex items-start justify-between gap-4 py-1.5 text-sm">
      <span className="shrink-0 text-gray-500">{label}</span>
      <span className="min-w-0 break-all text-right font-medium text-gray-800">{children}</span>
    </div>
  );
}

function DatabaseSummary({ status }: { status: SetupStatus }) {
  const db = status.database;
  return (
    <div className="rounded-xl border border-gray-200 bg-gray-50/70 px-4 py-2.5">
      <InfoRow label="数据库类型">{db.label || db.type}</InfoRow>
      <InfoRow label="连接地址">{db.jdbcUrl}</InfoRow>
      <InfoRow label="用户名">{db.username}</InfoRow>
      <InfoRow label="Schema">{db.schema}</InfoRow>
      <InfoRow label="配置来源">{sourceLabel(db.source)}</InfoRow>
      <InfoRow label="口令">{db.passwordConfigured ? '已配置（不显示）' : '未配置'}</InfoRow>
    </div>
  );
}

function MigrationList({ items }: { items: SetupMigrationInfo[] }) {
  if (items.length === 0) {
    return <div className="text-xs text-gray-400">没有待执行的迁移脚本</div>;
  }
  return (
    <ul className="space-y-1.5">
      {items.map((item) => (
        <li key={item.version} className="flex items-start gap-2 text-sm text-gray-700">
          <CheckCircle2 size={15} className="mt-0.5 shrink-0 text-indigo-500" />
          <span>
            <span className="font-medium">V{item.version}</span>
            <span className="ml-2 text-gray-500">{item.description}</span>
          </span>
        </li>
      ))}
    </ul>
  );
}

function Stepper({ step }: { step: InstallStep }) {
  const steps = ['数据库连接', '创建管理员', '完成'];
  return (
    <ol className="mb-6 flex items-center gap-2">
      {steps.map((label, index) => {
        const done = index < step;
        const active = index === step;
        return (
          <li key={label} className="flex min-w-0 flex-1 items-center gap-2">
            <div className="flex items-center gap-2">
              <span
                className={`flex h-7 w-7 shrink-0 items-center justify-center rounded-full text-xs font-semibold ${
                  done
                    ? 'bg-emerald-500 text-white'
                    : active
                      ? 'bg-gray-900 text-white'
                      : 'bg-gray-100 text-gray-400'
                }`}
              >
                {done ? <CheckCircle2 size={14} /> : index + 1}
              </span>
              <span className={`hidden text-xs font-medium sm:inline ${active ? 'text-gray-900' : 'text-gray-400'}`}>
                {label}
              </span>
            </div>
            {index < steps.length - 1 && <div className="h-px flex-1 bg-gray-200" />}
          </li>
        );
      })}
    </ol>
  );
}

export default function SetupPage() {
  const navigate = useNavigate();
  const isAuthenticated = useAuthStore((s) => s.isAuthenticated);
  const user = useAuthStore((s) => s.user);
  const login = useAuthStore((s) => s.login);
  const logout = useAuthStore((s) => s.logout);
  const isAdmin = isAuthenticated && user?.role === 'admin';

  const [status, setStatus] = useState<SetupStatus | null>(null);
  const [loading, setLoading] = useState(true);
  const [loadError, setLoadError] = useState('');
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const [justInstalled, setJustInstalled] = useState(false);

  // 首次安装表单
  const [step, setStep] = useState<InstallStep>(0);
  const [formInitialized, setFormInitialized] = useState(false);
  const [dbType, setDbType] = useState('postgresql');
  const [jdbcUrl, setJdbcUrl] = useState('');
  const [dbUsername, setDbUsername] = useState('');
  const [dbPassword, setDbPassword] = useState('');
  const [testResult, setTestResult] = useState<SetupDatabaseTestResult | null>(null);
  const [testPassed, setTestPassed] = useState(false);
  const [adminUsername, setAdminUsername] = useState('');
  const [adminEmail, setAdminEmail] = useState('');
  const [adminPassword, setAdminPassword] = useState('');
  const [adminPasswordConfirm, setAdminPasswordConfirm] = useState('');

  // 升级阶段登录与结果
  const [loginUsername, setLoginUsername] = useState('');
  const [loginPassword, setLoginPassword] = useState('');
  const [upgradeResult, setUpgradeResult] = useState<SetupUpgradeResult | null>(null);

  const refreshStatus = useCallback(async () => {
    try {
      const res = await api.getSetupStatus();
      setStatus(res.data);
    } catch {
      // 静默刷新失败时保留当前页面状态
    }
  }, []);

  const loadStatus = useCallback(async () => {
    setLoading(true);
    setLoadError('');
    try {
      const res = await api.getSetupStatus();
      setStatus(res.data);
    } catch (e: any) {
      setLoadError(e?.message || '无法获取系统状态');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void loadStatus();
  }, [loadStatus]);

  useEffect(() => {
    if (!status || formInitialized || status.phase !== 'INSTALL') return;
    setDbType(status.database.type || 'postgresql');
    setJdbcUrl(status.database.jdbcUrl || '');
    setDbUsername(status.database.username || '');
    setFormInitialized(true);
  }, [status, formInitialized]);

  const selectedType = useMemo(
    () => status?.databaseTypes.find((option) => option.type === dbType),
    [status, dbType],
  );

  const invalidateTest = () => {
    setTestPassed(false);
    setTestResult(null);
  };

  const handleDbTypeChange = (value: string) => {
    setDbType(value);
    const option = status?.databaseTypes.find((item) => item.type === value);
    if (option) setJdbcUrl(option.jdbcUrlExample);
    invalidateTest();
  };

  const handleTestConnection = async () => {
    setBusy(true);
    setError('');
    setTestResult(null);
    setTestPassed(false);
    try {
      const res = await api.testSetupDatabase({
        dbType, jdbcUrl, username: dbUsername, password: dbPassword,
      });
      setTestResult(res.data);
      setTestPassed(res.data.ok);
    } catch (e: any) {
      setTestResult({ ok: false, message: e?.message || '连接测试失败' });
    } finally {
      setBusy(false);
    }
  };

  const handleInstall = async (event: FormEvent) => {
    event.preventDefault();
    if (adminPassword !== adminPasswordConfirm) {
      setError('两次输入的管理员密码不一致');
      return;
    }
    setBusy(true);
    setError('');
    try {
      const res = await api.installBizAgent({
        dbType, jdbcUrl, username: dbUsername, password: dbPassword,
        adminUsername: adminUsername.trim(),
        adminEmail: adminEmail.trim(),
        adminPassword,
      });
      setJustInstalled(true);
      setStatus(res.data);
      setStep(2);
      setDbPassword('');
      setAdminPassword('');
      setAdminPasswordConfirm('');
    } catch (e: any) {
      setError(e?.message || '安装失败');
      await refreshStatus();
    } finally {
      setBusy(false);
    }
  };

  const handleLogin = async (event: FormEvent) => {
    event.preventDefault();
    setBusy(true);
    setError('');
    try {
      await login(loginUsername.trim(), loginPassword);
      setLoginPassword('');
    } catch (e: any) {
      setError(e?.message || '登录失败');
    } finally {
      setBusy(false);
    }
  };

  const handleUpgrade = async () => {
    setBusy(true);
    setError('');
    try {
      const res = await api.upgradeBizAgent();
      setUpgradeResult(res.data);
      await refreshStatus();
    } catch (e: any) {
      setError(e?.message || '升级失败');
      await refreshStatus();
    } finally {
      setBusy(false);
    }
  };

  if (!status) {
    return (
      <div className="flex min-h-screen items-center justify-center bg-gray-50 px-4">
        <div className="w-full max-w-md rounded-2xl border border-gray-200 bg-white p-8 text-center shadow-sm">
          {loading ? (
            <>
              <Spinner size={22} />
              <p className="mt-3 text-sm text-gray-500">正在检查安装状态…</p>
            </>
          ) : (
            <>
              <AlertTriangle size={22} className="mx-auto text-amber-500" />
              <p className="mt-3 text-sm text-gray-600">{loadError || '无法获取系统状态'}</p>
              <Button className="mt-5" variant="secondary" onClick={() => void loadStatus()}>
                <RefreshCw size={14} /> 重试
              </Button>
            </>
          )}
        </div>
      </div>
    );
  }

  const header = (
    <header className="mb-6 flex items-center justify-between gap-4">
      <div className="flex items-center gap-3">
        <div className="flex h-10 w-10 items-center justify-center rounded-xl bg-gray-900 text-white">
          <ShieldCheck size={20} />
        </div>
        <div>
          <div className="text-lg font-semibold tracking-tight text-gray-900">BizAgent</div>
          <div className="text-xs text-gray-500">安装与升级向导</div>
        </div>
      </div>
      <div className="text-right text-[11px] leading-relaxed text-gray-400">
        <div>应用版本 v{status.appVersion}</div>
        <div>数据库 schema V{status.currentSchemaVersion}</div>
      </div>
    </header>
  );

  const footer = (
    <footer className="mt-auto pt-8 text-center text-[11px] leading-relaxed text-gray-400">
      当前仅支持 PostgreSQL 作为平台主库，MySQL / Oracle / SQL Server 的适配接口已预留，将在后续版本开放
    </footer>
  );

  const pageShell = (content: ReactNode) => (
    <div className="min-h-screen bg-gradient-to-b from-gray-50 to-white">
      <div className="mx-auto flex min-h-screen w-full max-w-3xl flex-col px-4 py-8 md:py-12">
        {header}
        {error && <Alert tone="error" onClose={() => setError('')}>{error}</Alert>}
        {content}
        {footer}
      </div>
    </div>
  );

  // 首次安装
  if (status.phase === 'INSTALL' || justInstalled) {
    return pageShell(
      <>
        <Stepper step={step} />
        {step === 0 && (
          <section className="rounded-2xl border border-gray-200 bg-white p-6 shadow-sm">
            <h1 className="text-xl font-semibold text-gray-900">连接数据库</h1>
            <p className="mt-1 text-sm leading-relaxed text-gray-500">
              填写平台主库连接信息并测试连通性。安装完成后配置会加密保存到
              <code className="mx-1 rounded bg-gray-100 px-1.5 py-0.5 text-xs">data/setup/database.json</code>，
              后续启动优先使用该配置。
            </p>
            {!status.databaseReachable && status.message && (
              <Alert tone="warning">{status.message}</Alert>
            )}
            <div className="mt-4 grid gap-4">
              <Field label="数据库类型" hint="多数据库适配框架已预留，当前版本仅 PostgreSQL 可直接使用">
                <Select
                  value={dbType}
                  onChange={(e) => handleDbTypeChange(e.target.value)}
                  disabled={busy}
                >
                  {status.databaseTypes.map((option) => (
                    <option key={option.type} value={option.type} disabled={!option.supported}>
                      {option.label}{option.supported ? '' : '（即将支持）'}
                    </option>
                  ))}
                </Select>
              </Field>
              <Field label="JDBC 连接串" required>
                <Input
                  value={jdbcUrl}
                  onChange={(e) => { setJdbcUrl(e.target.value); invalidateTest(); }}
                  placeholder={selectedType?.jdbcUrlExample || 'jdbc:postgresql://localhost:5432/bizagent'}
                  disabled={busy}
                />
              </Field>
              <div className="grid gap-4 sm:grid-cols-2">
                <Field label="用户名" required>
                  <Input
                    value={dbUsername}
                    onChange={(e) => { setDbUsername(e.target.value); invalidateTest(); }}
                    placeholder="bizagent"
                    autoComplete="off"
                    disabled={busy}
                  />
                </Field>
                <Field
                  label="密码"
                  hint={status.database.passwordConfigured
                    ? '留空则沿用当前生效配置中的口令'
                    : '当前未配置口令，请填写数据库密码'}
                >
                  <Input
                    type="password"
                    value={dbPassword}
                    onChange={(e) => { setDbPassword(e.target.value); invalidateTest(); }}
                    placeholder={status.database.passwordConfigured ? '已配置，留空保持不变' : '数据库密码'}
                    autoComplete="new-password"
                    disabled={busy}
                  />
                </Field>
              </div>
              <div className="text-xs text-gray-400">
                当前配置来源：{sourceLabel(status.database.source)}
              </div>
              {testResult && (
                <Alert tone={testResult.ok ? 'success' : 'error'}>
                  {testResult.message}
                </Alert>
              )}
              <div className="flex flex-wrap items-center justify-between gap-3 pt-2">
                <Button
                  type="button"
                  variant="secondary"
                  onClick={() => void handleTestConnection()}
                  disabled={busy || !jdbcUrl.trim() || !dbUsername.trim()}
                >
                  {busy ? <Spinner size={14} /> : <Database size={14} />}
                  测试连接
                </Button>
                <Button
                  type="button"
                  variant="primary"
                  onClick={() => { setError(''); setStep(1); }}
                  disabled={!testPassed || busy}
                >
                  下一步 <ArrowRight size={14} />
                </Button>
              </div>
              {!testPassed && !busy && (
                <div className="text-[11px] text-gray-400">请先测试连接，通过后继续</div>
              )}
            </div>
          </section>
        )}

        {step === 1 && (
          <form onSubmit={handleInstall} className="rounded-2xl border border-gray-200 bg-white p-6 shadow-sm">
            <h1 className="text-xl font-semibold text-gray-900">创建管理员账号</h1>
            <p className="mt-1 text-sm leading-relaxed text-gray-500">
              该账号用于登录管理后台并完成后续 LLM 供应商、数据源、扩展包等配置，请妥善保管。
            </p>
            <div className="mt-4 rounded-xl border border-gray-200 bg-gray-50/70 px-4 py-2.5">
              <InfoRow label="数据库类型">{selectedType?.label || dbType}</InfoRow>
              <InfoRow label="连接地址">{jdbcUrl}</InfoRow>
              <InfoRow label="用户名">{dbUsername}</InfoRow>
              <InfoRow label="口令">{dbPassword ? '已输入' : '沿用当前配置'}</InfoRow>
            </div>
            <div className="mt-4 grid gap-4">
              <Field label="管理员用户名" required>
                <Input
                  value={adminUsername}
                  onChange={(e) => setAdminUsername(e.target.value)}
                  placeholder="3-50 个字符"
                  minLength={3}
                  maxLength={50}
                  autoComplete="username"
                  required
                  disabled={busy}
                />
              </Field>
              <Field label="管理员邮箱" required>
                <Input
                  type="email"
                  value={adminEmail}
                  onChange={(e) => setAdminEmail(e.target.value)}
                  placeholder="admin@example.com"
                  autoComplete="email"
                  maxLength={100}
                  required
                  disabled={busy}
                />
              </Field>
              <div className="grid gap-4 sm:grid-cols-2">
                <Field label="管理员密码" required>
                  <Input
                    type="password"
                    value={adminPassword}
                    onChange={(e) => setAdminPassword(e.target.value)}
                    placeholder="6-100 个字符"
                    minLength={6}
                    maxLength={100}
                    autoComplete="new-password"
                    required
                    disabled={busy}
                  />
                </Field>
                <Field label="确认密码" required>
                  <Input
                    type="password"
                    value={adminPasswordConfirm}
                    onChange={(e) => setAdminPasswordConfirm(e.target.value)}
                    placeholder="再次输入密码"
                    minLength={6}
                    maxLength={100}
                    autoComplete="new-password"
                    required
                    disabled={busy}
                  />
                </Field>
              </div>
              <Alert tone="warning">
                点击「开始安装」后会在单个数据库事务中创建全部数据表并写入管理员账号；
                安装失败会自动回滚。安装完成后向导将锁定，不能通过公网重复执行。
              </Alert>
              <div className="flex items-center justify-between gap-3 pt-2">
                <Button
                  type="button"
                  variant="secondary"
                  onClick={() => { setError(''); setStep(0); }}
                  disabled={busy}
                >
                  上一步
                </Button>
                <Button type="submit" variant="primary" disabled={busy}>
                  {busy ? <Spinner size={14} /> : <ShieldCheck size={14} />}
                  开始安装
                </Button>
              </div>
            </div>
          </form>
        )}

        {step === 2 && (
          <section className="rounded-2xl border border-emerald-200 bg-white p-8 text-center shadow-sm">
            <div className="mx-auto flex h-14 w-14 items-center justify-center rounded-2xl bg-emerald-50 text-emerald-600">
              <CheckCircle2 size={28} />
            </div>
            <h1 className="mt-4 text-xl font-semibold text-gray-900">安装完成</h1>
            <p className="mt-1 text-sm text-gray-500">
              BizAgent v{status.appVersion} 已完成初始化，请使用刚创建的管理员账号登录。
            </p>
            <div className="mx-auto mt-5 max-w-md">
              <DatabaseSummary status={status} />
            </div>
            <div className="mt-6 flex justify-center gap-3">
              <Button variant="primary" onClick={() => navigate('/login', { replace: true })}>
                前往登录 <ArrowRight size={14} />
              </Button>
            </div>
          </section>
        )}
      </>,
    );
  }

  // 数据库升级
  if (status.phase === 'UPGRADE') {
    return pageShell(
      <>
        <section className="rounded-2xl border border-gray-200 bg-white p-6 shadow-sm">
          <div className="flex items-start justify-between gap-4">
            <div>
              <h1 className="text-xl font-semibold text-gray-900">{phaseTitle(status.phase)}</h1>
              <p className="mt-1 text-sm leading-relaxed text-gray-500">
                {status.message || '数据库结构需要升级到当前应用版本。'}
              </p>
            </div>
            <span className="inline-flex shrink-0 items-center gap-1.5 rounded-full bg-amber-50 px-2.5 py-1 text-xs font-medium text-amber-700">
              <AlertTriangle size={13} /> 待升级
            </span>
          </div>

          <div className="mt-5 grid gap-4 md:grid-cols-2">
            <div className="rounded-xl border border-gray-200 bg-gray-50/70 px-4 py-2.5">
              <InfoRow label="当前数据库版本">V{status.installedSchemaVersion ?? 1}</InfoRow>
              <InfoRow label="目标数据库版本">V{status.currentSchemaVersion}</InfoRow>
              <InfoRow label="应用版本">v{status.appVersion}</InfoRow>
            </div>
            <DatabaseSummary status={status} />
          </div>

          <div className="mt-5">
            <div className="mb-2 text-xs font-medium text-gray-500">待执行的迁移脚本</div>
            <MigrationList items={status.pendingMigrations} />
          </div>

          <div className="mt-5">
            {!isAdmin ? (
              <div className="rounded-xl border border-gray-200 bg-gray-50/70 p-4">
                {isAuthenticated ? (
                  <>
                    <Alert tone="warning">
                      当前登录账号「{user?.username}」不是管理员，无法执行升级。
                      请退出后使用管理员账号登录。
                    </Alert>
                    <Button variant="secondary" onClick={() => { logout(); setError(''); }}>
                      退出当前账号
                    </Button>
                  </>
                ) : (
                  <form onSubmit={handleLogin} className="space-y-4">
                    <div className="flex items-center gap-2 text-sm font-medium text-gray-700">
                      <Lock size={15} className="text-gray-400" /> 管理员登录后继续升级
                    </div>
                    <div className="grid gap-4 sm:grid-cols-2">
                      <Field label="管理员用户名" required>
                        <Input
                          value={loginUsername}
                          onChange={(e) => setLoginUsername(e.target.value)}
                          autoComplete="username"
                          required
                          disabled={busy}
                        />
                      </Field>
                      <Field label="密码" required>
                        <Input
                          type="password"
                          value={loginPassword}
                          onChange={(e) => setLoginPassword(e.target.value)}
                          autoComplete="current-password"
                          required
                          disabled={busy}
                        />
                      </Field>
                    </div>
                    <Button type="submit" variant="primary" disabled={busy}>
                      {busy ? <Spinner size={14} /> : <Lock size={14} />}
                      登录并继续
                    </Button>
                  </form>
                )}
              </div>
            ) : (
              <div className="rounded-xl border border-gray-200 bg-gray-50/70 p-4">
                <div className="flex flex-wrap items-center justify-between gap-3">
                  <div className="text-sm text-gray-600">
                    当前管理员：<span className="font-medium text-gray-900">{user?.username}</span>
                  </div>
                  <Button variant="ghost" size="sm" onClick={() => { logout(); setError(''); }}>
                    切换账号
                  </Button>
                </div>
                <Alert tone="warning">
                  升级会暂停业务 API（公开分享 / 嵌入接口除外），并在单个事务中执行全部迁移脚本，
                  失败会自动回滚。请确认已完成数据库备份。
                </Alert>
                <Button
                  variant="primary"
                  onClick={() => void handleUpgrade()}
                  disabled={busy || status.pendingMigrations.length === 0}
                >
                  {busy ? <Spinner size={14} /> : <ArrowRight size={14} />}
                  开始升级
                </Button>
              </div>
            )}
          </div>
        </section>
      </>,
    );
  }

  // 已完成 / 阻塞状态
  return pageShell(
    <section className="rounded-2xl border border-gray-200 bg-white p-6 shadow-sm">
      <div className="flex items-start gap-4">
        <div
          className={`flex h-12 w-12 shrink-0 items-center justify-center rounded-2xl ${
            status.phase === 'READY'
              ? 'bg-emerald-50 text-emerald-600'
              : 'bg-amber-50 text-amber-600'
          }`}
        >
          {status.phase === 'READY' ? <CheckCircle2 size={24} /> : <AlertTriangle size={24} />}
        </div>
        <div className="min-w-0">
          <h1 className="text-xl font-semibold text-gray-900">{phaseTitle(status.phase)}</h1>
          <p className="mt-1 text-sm leading-relaxed text-gray-500">
            {status.message || (status.phase === 'READY' ? '系统已就绪' : '请检查数据库状态')}
          </p>
        </div>
      </div>

      {status.phase === 'READY' && upgradeResult && (
        <div className="mt-4">
          <Alert tone="success">
            升级已完成：共应用 {upgradeResult.appliedMigrations.length} 个迁移脚本，
            当前数据库版本 V{upgradeResult.schemaVersion}。
          </Alert>
        </div>
      )}

      <div className="mt-5 grid gap-4 md:grid-cols-2">
        <div className="rounded-xl border border-gray-200 bg-gray-50/70 px-4 py-2.5">
          <InfoRow label="应用版本">v{status.appVersion}</InfoRow>
          <InfoRow label="数据库版本">
            {status.installedSchemaVersion != null ? `V${status.installedSchemaVersion}` : '未初始化'}
          </InfoRow>
          <InfoRow label="应用支持版本">V{status.currentSchemaVersion}</InfoRow>
          <InfoRow label="数据库可达">
            {status.databaseReachable ? '是' : '否'}
          </InfoRow>
        </div>
        <DatabaseSummary status={status} />
      </div>

      {status.phase === 'READY' && upgradeResult && upgradeResult.appliedMigrations.length > 0 && (
        <div className="mt-5">
          <div className="mb-2 text-xs font-medium text-gray-500">本次应用的迁移脚本</div>
          <MigrationList items={upgradeResult.appliedMigrations} />
        </div>
      )}

      <div className="mt-6 flex flex-wrap items-center gap-3">
        {status.phase === 'READY' ? (
          <Button
            variant="primary"
            onClick={() => navigate(isAuthenticated ? '/admin' : '/login', { replace: true })}
          >
            {isAuthenticated ? '进入管理后台' : '前往登录'} <ArrowRight size={14} />
          </Button>
        ) : (
          <Button variant="secondary" onClick={() => void loadStatus()} disabled={loading}>
            {loading ? <Spinner size={14} /> : <RefreshCw size={14} />}
            重新检查
          </Button>
        )}
      </div>

      {status.phase === 'DATABASE_UNAVAILABLE' && (
        <div className="mt-4 text-xs leading-relaxed text-gray-400">
          如果数据库服务已恢复但页面仍显示异常，请稍候重试；确认需要重新安装时，
          请先备份并移除 data/setup/installed.json 后再访问安装向导。
        </div>
      )}
    </section>,
  );
}
