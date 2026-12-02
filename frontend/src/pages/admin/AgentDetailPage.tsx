import { useEffect, useState } from 'react';
import { useParams, useNavigate } from 'react-router-dom';
import { ArrowLeft, Code2, Copy, ExternalLink, Key, Package, Plus, RefreshCw, Trash2 } from 'lucide-react';
import * as api from '../../services/api';
import { toast } from '../../components/common/feedback';
import { useSkillStore } from '../../stores/skillStore';
import { useAdminStore } from '../../stores/adminStore';
import type { AgentItem, AgentSkillItem, ExtensionItem } from '../../types/admin';
import {
  Alert, Badge, Button, Card, Field, IconButton, Input, PageHeader, Select, Textarea,
} from '../../components/admin/ui';

export default function AgentDetailPage() {
  const { id } = useParams<{ id: string }>();
  const navigate = useNavigate();
  const { skills, loadSkills } = useSkillStore();
  const { providers, loadProviders } = useAdminStore();
  const [agent, setAgent] = useState<AgentItem | null>(null);
  const [agentSkills, setAgentSkills] = useState<AgentSkillItem[]>([]);
  const [agentExtensions, setAgentExtensions] = useState<{ extCode: string; extName: string; version: string; status: string }[]>([]);
  const [extensions, setExtensions] = useState<ExtensionItem[]>([]);
  const [form, setForm] = useState({ name: '', description: '', systemPrompt: '', providerId: '' });
  const [embed, setEmbed] = useState<api.AgentEmbedConfig | null>(null);
  const [embedLoading, setEmbedLoading] = useState(true);
  const [embedSaving, setEmbedSaving] = useState(false);

  useEffect(() => { loadSkills(); loadProviders(); }, [loadSkills, loadProviders]);

  useEffect(() => {
    if (!id) return;
    api.getAgent(Number(id)).then((r) => {
      setAgent(r.data);
      setForm({
        name: r.data.name,
        description: r.data.description || '',
        systemPrompt: r.data.systemPrompt || '',
        providerId: r.data.provider?.id ? String(r.data.provider.id) : '',
      });
    });
    api.getAgentSkills(Number(id)).then((r) => setAgentSkills(r.data));
    api.getAgentExtensions(Number(id)).then((r) => setAgentExtensions(r.data)).catch(() => setAgentExtensions([]));
    api.getAgentEmbedConfig(Number(id))
      .then((r) => setEmbed(r.data))
      .catch(() => setEmbed(null))
      .finally(() => setEmbedLoading(false));
    api.getExtensions()
      .then((r) => setExtensions((r.data || []).filter((e) => e.status === 'enabled')))
      .catch(() => setExtensions([]));
  }, [id]);

  const handleUpdate = async () => {
    if (!id) return;
    await api.updateAgent(Number(id), { ...form, providerId: form.providerId ? Number(form.providerId) : null });
    const r = await api.getAgent(Number(id));
    setAgent(r.data);
  };

  const handleBindSkill = async (skillId: number) => {
    if (!id) return;
    await api.bindAgentSkill(Number(id), skillId);
    const r = await api.getAgentSkills(Number(id));
    setAgentSkills(r.data);
  };

  const handleUnbindSkill = async (skillId: number) => {
    if (!id) return;
    await api.unbindAgentSkill(Number(id), skillId);
    setAgentSkills((prev) => prev.filter((s) => s.skill.id !== skillId));
  };

  const handleBindExtension = async (extCode: string) => {
    if (!id) return;
    await api.bindAgentExtension(Number(id), extCode);
    const r = await api.getAgentExtensions(Number(id));
    setAgentExtensions(r.data);
  };

  const handleUnbindExtension = async (extCode: string) => {
    if (!id) return;
    await api.unbindAgentExtension(Number(id), extCode);
    setAgentExtensions((prev) => prev.filter((e) => e.extCode !== extCode));
  };

  const handleGenerateAesKey = async () => {
    if (!id) return;
    const r = await api.generateAesKey(Number(id));
    setAgent((prev) => prev ? { ...prev, aesKey: r.data.aesKey } : null);
  };

  const handleRegenerateToken = async () => {
    if (!id) return;
    const r = await api.regenerateShareToken(Number(id));
    setAgent((prev) => prev ? { ...prev, shareToken: r.data.shareToken } : null);
    if (embed) setEmbed({ ...embed, shareToken: r.data.shareToken });
  };

  const handleSaveEmbed = async () => {
    if (!id || !embed) return;
    setEmbedSaving(true);
    try {
      const r = await api.updateAgentEmbedConfig(Number(id), {
        enabled: embed.enabled,
        title: embed.title,
        welcomeMessage: embed.welcomeMessage,
        icon: embed.icon,
        themeColor: embed.themeColor,
        position: embed.position,
        allowedOrigins: embed.allowedOrigins,
        showBranding: embed.showBranding,
      });
      setEmbed(r.data);
      toast.success('嵌入设置已保存');
    } catch (error) {
      toast.error((error as Error).message);
    } finally {
      setEmbedSaving(false);
    }
  };

  const copyText = async (text: string, successMessage: string) => {
    try {
      await navigator.clipboard.writeText(text);
      toast.success(successMessage);
    } catch {
      toast.error('复制失败，请手动选中后复制');
    }
  };

  if (!agent) return <div className="py-16 text-center text-sm text-gray-400">加载中...</div>;

  const boundSkillIds = new Set(agentSkills.map((s) => s.skill.id));
  const shareUrl = agent.shareToken ? `${window.location.origin}/agent/${agent.shareToken}` : '';
  const embedSnippet = agent.shareToken
    ? `<script async src="${window.location.origin}/embed.js" data-agent="${agent.shareToken}"></script>`
    : '';

  return (
    <div>
      <button
        onClick={() => navigate('/admin/agents')}
        className="mb-4 inline-flex items-center gap-1.5 text-[13px] text-gray-500 transition-colors hover:text-gray-800 cursor-pointer"
      >
        <ArrowLeft size={15} /> 返回智能体列表
      </button>

      <PageHeader
        title={agent.name}
        description={agent.description || '配置智能体的提示词、模型、技能包与扩展包'}
        actions={<Button variant="primary" onClick={handleUpdate}>保存修改</Button>}
      />

      <div className="grid grid-cols-1 gap-5 lg:grid-cols-2">
        <Card title="基本信息">
          <div className="space-y-4">
            <Field label="名称">
              <Input value={form.name} onChange={(e) => setForm({ ...form, name: e.target.value })} />
            </Field>
            <Field label="描述">
              <Input value={form.description} onChange={(e) => setForm({ ...form, description: e.target.value })} />
            </Field>
            <Field label="系统提示词" hint="留空则使用平台默认提示词">
              <Textarea rows={5} value={form.systemPrompt} onChange={(e) => setForm({ ...form, systemPrompt: e.target.value })} />
            </Field>
            <Field label="LLM 供应商" hint="未选择时使用平台默认供应商">
              <Select value={form.providerId} onChange={(e) => setForm({ ...form, providerId: e.target.value })}>
                <option value="">平台默认</option>
                {providers.map((p) => <option key={p.id} value={p.id}>{p.name}（{p.providerType}）</option>)}
              </Select>
            </Field>
          </div>
        </Card>

        <Card title="分享与密钥" description="分享链接可匿名访问该智能体">
          <div className="space-y-5">
            <div>
              <div className="mb-1.5 text-xs font-medium text-gray-600">公开链接</div>
              {shareUrl ? (
                <div className="flex items-center gap-2 rounded-lg border border-gray-200 bg-gray-50 px-3 py-2">
                  <code className="min-w-0 flex-1 truncate text-[11px] text-gray-600">{shareUrl}</code>
                  <IconButton aria-label="复制" onClick={() => navigator.clipboard.writeText(shareUrl)}><Copy size={14} /></IconButton>
                  <a href={`/agent/${agent.shareToken}`} target="_blank" rel="noreferrer"
                    className="inline-flex h-8 w-8 items-center justify-center rounded-lg text-gray-400 hover:bg-gray-100 hover:text-gray-700">
                    <ExternalLink size={14} />
                  </a>
                </div>
              ) : (
                <div className="text-xs text-gray-400">尚未生成分享链接</div>
              )}
              <Button size="sm" className="mt-2" onClick={handleRegenerateToken}>
                <RefreshCw size={13} /> {agent.shareToken ? '重新生成链接' : '生成分享链接'}
              </Button>
            </div>

            <div>
              <div className="mb-1.5 text-xs font-medium text-gray-600">AES 密钥（外部系统用户名解密）</div>
              {agent.aesKey ? (
                <code className="block break-all rounded-lg bg-gray-50 px-3 py-2 text-[11px] text-gray-600">{agent.aesKey}</code>
              ) : (
                <div className="text-xs text-gray-400">尚未生成</div>
              )}
              <Button size="sm" className="mt-2" onClick={handleGenerateAesKey}>
                <Key size={13} /> 生成密钥
              </Button>
            </div>
          </div>
        </Card>

        <Card
          className="lg:col-span-2"
          title="网页嵌入"
          description="生成一段脚本，即可把智能体以悬浮图标嵌入其他系统或网页，访客点击后直接对话。"
          actions={
            <Button variant="primary" onClick={handleSaveEmbed} disabled={embedSaving || !embed}>
              {embedSaving ? '保存中…' : '保存嵌入设置'}
            </Button>
          }
        >
          {embedLoading ? (
            <div className="py-8 text-center text-sm text-gray-400">加载中...</div>
          ) : !embed ? (
            <div className="py-8 text-center text-sm text-gray-400">嵌入配置加载失败，请刷新页面重试。</div>
          ) : (
            <div className="grid gap-6 lg:grid-cols-[minmax(0,1.05fr)_minmax(0,0.95fr)]">
              <div className="space-y-4">
                <label className="flex cursor-pointer items-start gap-3 rounded-lg border border-gray-200 px-3.5 py-3 transition-colors hover:border-gray-300">
                  <input
                    type="checkbox"
                    checked={embed.enabled}
                    onChange={(e) => setEmbed({ ...embed, enabled: e.target.checked })}
                    className="mt-0.5 h-4 w-4 cursor-pointer rounded border-gray-300 text-indigo-600 focus:ring-indigo-500"
                  />
                  <span className="min-w-0">
                    <span className="block text-sm font-medium text-gray-800">启用悬浮聊天入口</span>
                    <span className="mt-0.5 block text-xs leading-relaxed text-gray-500">
                      关闭后加载器不会渲染图标，已嵌入的页面也会自动隐藏。
                    </span>
                  </span>
                </label>

                <div className="grid gap-4 sm:grid-cols-2">
                  <Field label="悬浮窗标题">
                    <Input
                      value={embed.title}
                      maxLength={200}
                      onChange={(e) => setEmbed({ ...embed, title: e.target.value })}
                      placeholder="智能助手"
                    />
                  </Field>
                  <Field label="悬浮位置">
                    <Select
                      value={embed.position}
                      onChange={(e) => setEmbed({ ...embed, position: e.target.value as 'left' | 'right' })}
                    >
                      <option value="right">右下角</option>
                      <option value="left">左下角</option>
                    </Select>
                  </Field>
                </div>

                <Field label="欢迎语" hint="面板打开且还没有消息时展示。">
                  <Textarea
                    rows={3}
                    value={embed.welcomeMessage}
                    maxLength={2000}
                    onChange={(e) => setEmbed({ ...embed, welcomeMessage: e.target.value })}
                  />
                </Field>

                <div className="grid gap-4 sm:grid-cols-2">
                  <Field label="图标" hint="emoji（如 🤖）或图片地址；留空使用智能体 logo">
                    <Input
                      value={embed.icon}
                      maxLength={500}
                      onChange={(e) => setEmbed({ ...embed, icon: e.target.value })}
                      placeholder="🤖"
                    />
                  </Field>
                  <Field label="主题色" hint="悬浮按钮与输入框强调色">
                    <div className="flex items-center gap-2">
                      <input
                        type="color"
                        aria-label="主题色"
                        value={embed.themeColor}
                        onChange={(e) => setEmbed({ ...embed, themeColor: e.target.value })}
                        className="h-9 w-10 shrink-0 cursor-pointer rounded-lg border border-gray-200 bg-white p-1"
                      />
                      <Input
                        value={embed.themeColor}
                        maxLength={7}
                        onChange={(e) => setEmbed({ ...embed, themeColor: e.target.value })}
                      />
                    </div>
                  </Field>
                </div>

                <Field
                  label="允许嵌入的域名"
                  hint="留空表示任意网站可嵌入。支持 app.example.com（任意协议/端口）、https://app.example.com、*.example.com，逗号或换行分隔。"
                >
                  <Textarea
                    rows={3}
                    value={embed.allowedOrigins}
                    onChange={(e) => setEmbed({ ...embed, allowedOrigins: e.target.value })}
                    placeholder="app.example.com, *.corp.example.com"
                  />
                </Field>

                <label className="flex cursor-pointer items-center gap-2 text-xs text-gray-600">
                  <input
                    type="checkbox"
                    checked={embed.showBranding}
                    onChange={(e) => setEmbed({ ...embed, showBranding: e.target.checked })}
                    className="h-4 w-4 cursor-pointer rounded border-gray-300 text-indigo-600 focus:ring-indigo-500"
                  />
                  在面板底部显示 Powered by BizAgent
                </label>
              </div>

              <div className="space-y-3">
                <div className="rounded-xl border border-gray-200 bg-gray-50/70 p-4">
                  <div className="mb-2 flex items-center justify-between gap-2">
                    <div className="flex items-center gap-1.5 text-xs font-medium text-gray-600">
                      <Code2 size={14} /> 嵌入代码
                    </div>
                    <Button size="sm" onClick={() => copyText(embedSnippet, '嵌入代码已复制')} disabled={!agent.shareToken}>
                      <Copy size={13} /> 复制
                    </Button>
                  </div>
                  {agent.shareToken ? (
                    <pre className="whitespace-pre-wrap break-all rounded-lg bg-gray-900 px-3 py-2.5 text-[11px] leading-relaxed text-gray-100">
                      <code>{embedSnippet}</code>
                    </pre>
                  ) : (
                    <Alert tone="warning">
                      请先在「分享与密钥」中生成分享链接，嵌入代码依赖该令牌访问智能体。
                    </Alert>
                  )}
                  <div className="mt-3 flex flex-wrap gap-2">
                    <Button
                      size="sm"
                      disabled={!agent.shareToken}
                      onClick={() => window.open(`/embed/${agent.shareToken}?preview=1`, '_blank', 'noopener')}
                    >
                      <ExternalLink size={13} /> 预览面板
                    </Button>
                    <Button
                      size="sm"
                      disabled={!agent.shareToken}
                      onClick={() => copyText(`${window.location.origin}/agent/${agent.shareToken}`, '公开链接已复制')}
                    >
                      <Copy size={13} /> 复制公开链接
                    </Button>
                  </div>
                </div>

                <div className="space-y-2 text-[11px] leading-relaxed text-gray-500">
                  <p>
                    把代码粘贴到目标页面
                    <code className="mx-1 rounded bg-gray-100 px-1 py-0.5">&lt;/body&gt;</code>
                    之前即可。
                  </p>
                  <p>
                    目标站点若配置了 CSP，需要把
                    <code className="mx-1 break-all rounded bg-gray-100 px-1 py-0.5">{window.location.origin}</code>
                    加入 script-src、connect-src 与 frame-src。
                  </p>
                  <p>
                    需要识别宿主系统的登录用户时，在脚本标签上追加
                    <code className="mx-1 rounded bg-gray-100 px-1 py-0.5">data-user="AES 加密后的用户名"</code>
                    （使用上方 AES 密钥加密），即可跳过匿名额度。
                  </p>
                  <p>匿名访客受平台分享额度限制；如需更大额度，请为智能体生成 AES 密钥并由宿主系统传入身份。</p>
                </div>
              </div>
            </div>
          )}
        </Card>

        <Card
          className="lg:col-span-2"
          title="绑定的扩展包"
          description="绑定的扩展包工具会直接注入该智能体的工具白名单"
        >
          <div className="mb-3 flex flex-wrap gap-1.5">
            {extensions.filter((ext) => !agentExtensions.some((e) => e.extCode === ext.extCode)).map((ext) => (
              <button
                key={ext.extCode}
                onClick={() => handleBindExtension(ext.extCode)}
                className="inline-flex items-center gap-1 rounded-md border border-gray-200 bg-white px-2 py-1 text-[11px] text-gray-600 transition-colors hover:border-gray-300 hover:text-gray-900 cursor-pointer"
              >
                <Plus size={10} /> {ext.extName}
              </button>
            ))}
            {extensions.length === 0 && <span className="text-xs text-gray-400">暂无已启用的扩展包</span>}
          </div>

          {agentExtensions.length === 0 ? (
            <div className="rounded-lg border border-dashed border-gray-200 px-4 py-8 text-center text-xs text-gray-400">
              尚未绑定扩展包
            </div>
          ) : (
            <div className="overflow-hidden rounded-lg border border-gray-200">
              {agentExtensions.map((ext) => (
                <div key={ext.extCode} className="flex items-center gap-3 border-b border-gray-50 px-3 py-2.5 text-sm last:border-0">
                  <Package size={14} className="text-gray-400" />
                  <span className="font-medium text-gray-800">{ext.extName}</span>
                  <code className="text-[11px] text-gray-400">{ext.extCode} v{ext.version}</code>
                  <Badge tone={ext.status === 'enabled' ? 'green' : 'gray'}>{ext.status}</Badge>
                  <IconButton tone="danger" className="ml-auto" aria-label="解绑" onClick={() => handleUnbindExtension(ext.extCode)}>
                    <Trash2 size={14} />
                  </IconButton>
                </div>
              ))}
            </div>
          )}
        </Card>

        <Card
          className="lg:col-span-2"
          title="绑定的技能包"
          description="技能包决定提示词、资源引用与可用工具"
        >
          <div className="mb-3 flex flex-wrap gap-1.5">
            {skills.filter((s) => !boundSkillIds.has(s.id)).map((s) => (
              <button
                key={s.id}
                onClick={() => handleBindSkill(s.id)}
                className="inline-flex items-center gap-1 rounded-md border border-gray-200 bg-white px-2 py-1 text-[11px] text-gray-600 transition-colors hover:border-gray-300 hover:text-gray-900 cursor-pointer"
              >
                <Plus size={10} /> {s.displayName}
              </button>
            ))}
            {skills.length === 0 && <span className="text-xs text-gray-400">暂无技能包</span>}
          </div>

          {agentSkills.length === 0 ? (
            <div className="rounded-lg border border-dashed border-gray-200 px-4 py-8 text-center text-xs text-gray-400">
              尚未绑定技能包
            </div>
          ) : (
            <div className="overflow-hidden rounded-lg border border-gray-200">
              {agentSkills.map((as) => (
                <div key={as.id} className="flex items-center gap-3 border-b border-gray-50 px-3 py-2.5 text-sm last:border-0">
                  <span className="font-medium text-gray-800">{as.skill.displayName}</span>
                  <code className="text-[11px] text-gray-400">{as.skill.name}</code>
                  <IconButton tone="danger" className="ml-auto" aria-label="解绑" onClick={() => handleUnbindSkill(as.skill.id)}>
                    <Trash2 size={14} />
                  </IconButton>
                </div>
              ))}
            </div>
          )}
        </Card>
      </div>
    </div>
  );
}
