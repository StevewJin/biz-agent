import { useCallback, useEffect, useMemo, useState, type CSSProperties, type ReactNode } from 'react';
import { useParams, useSearchParams } from 'react-router-dom';
import { AlertTriangle, Bot, Loader2, MessageSquarePlus, ShieldAlert, X } from 'lucide-react';
import * as api from '../services/api';
import type { AgentEmbedPublicConfig } from '../services/api';
import { usePublicAgentStore } from '../stores/publicAgentStore';
import AgentMessageList from '../components/chat/AgentMessageList';
import AgentChatInput from '../components/chat/AgentChatInput';

function generateUUID(): string {
  if (typeof crypto !== 'undefined' && crypto.randomUUID) {
    return crypto.randomUUID();
  }
  return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, (c) => {
    const r = (Math.random() * 16) | 0;
    return (c === 'x' ? r : (r & 0x3) | 0x8).toString(16);
  });
}

/** iframe 场景下没有传递 sid 时的兜底：按标签页会话隔离 */
function resolveSessionId(shareToken: string, fromQuery: string | null): string {
  if (fromQuery && fromQuery.trim().length >= 8) {
    return fromQuery.trim();
  }
  const key = `bizagent-embed-session:${shareToken}`;
  try {
    const existing = sessionStorage.getItem(key);
    if (existing) return existing;
    const created = generateUUID();
    sessionStorage.setItem(key, created);
    return created;
  } catch {
    return generateUUID();
  }
}

function readParentOrigin(value: string | null): string | null {
  if (!value) return null;
  try {
    const url = new URL(value);
    return url.protocol === 'http:' || url.protocol === 'https:' ? url.origin : null;
  } catch {
    return null;
  }
}

function isImageSource(value: string): boolean {
  return /^(https?:)?\/\//i.test(value) || value.startsWith('/') || /^data:image\//i.test(value);
}

function toAbsoluteUrl(value: string): string {
  try {
    return new URL(value, window.location.origin).href;
  } catch {
    return value;
  }
}

function safeColor(value?: string): string {
  return value && /^#[0-9a-fA-F]{6}$/.test(value) ? value : '#6366F1';
}

/**
 * 同一 token / 会话只初始化一次。
 * StrictMode 下 effect 会执行两次，共享同一个 Promise 可避免重复创建匿名对话（额度只有 1 个）。
 */
let bootstrapKey: string | null = null;
let bootstrapPromise: Promise<void> | null = null;

function bootstrapChat(key: string, shareToken: string, sessionId: string, user?: string): Promise<void> {
  if (bootstrapKey === key && bootstrapPromise && usePublicAgentStore.getState().shareToken === shareToken) {
    return bootstrapPromise;
  }
  bootstrapKey = key;
  bootstrapPromise = (async () => {
    const store = usePublicAgentStore.getState();
    store.init(shareToken, sessionId, user);
    await store.loadConversations();
    const state = usePublicAgentStore.getState();
    if (state.conversations.length > 0) {
      await state.selectConversation(state.conversations[0].id);
    } else {
      await state.createConversation();
    }
  })();
  return bootstrapPromise;
}

function AgentMark({ config, accent, size }: {
  config: AgentEmbedPublicConfig;
  accent: string;
  size: number;
}) {
  const candidate = config.icon || config.logo || '';
  if (candidate && isImageSource(candidate)) {
    return (
      <img
        src={toAbsoluteUrl(candidate)}
        alt=""
        className="rounded-xl object-cover"
        style={{ width: size, height: size }}
      />
    );
  }
  if (config.icon) {
    return <span style={{ fontSize: Math.round(size * 0.55), lineHeight: 1 }}>{config.icon}</span>;
  }
  return (
    <div
      className="flex items-center justify-center rounded-xl"
      style={{ width: size, height: size, backgroundColor: `${accent}1A` }}
    >
      <Bot size={Math.round(size * 0.55)} style={{ color: accent }} />
    </div>
  );
}

export default function EmbedChatPage() {
  const { shareToken } = useParams<{ shareToken: string }>();
  const [searchParams] = useSearchParams();

  const encryptedUser = searchParams.get('user') || undefined;
  const isPreview = searchParams.get('preview') === '1';
  const parentOrigin = readParentOrigin(searchParams.get('parentOrigin'));
  const embedded = typeof window !== 'undefined' && window.parent !== window;
  const sidParam = searchParams.get('sid');
  // 只在令牌变化时重新生成，避免存储不可用时每次渲染都换一个匿名标识
  const sessionId = useMemo(
    () => resolveSessionId(shareToken || 'unknown', sidParam),
    [shareToken, sidParam],
  );

  const [config, setConfig] = useState<AgentEmbedPublicConfig | null>(null);
  const [status, setStatus] = useState<'loading' | 'ready' | 'error'>('loading');
  const [errorText, setErrorText] = useState('');

  // 加载嵌入配置
  useEffect(() => {
    if (!shareToken) {
      setStatus('error');
      setErrorText('缺少智能体访问令牌');
      return;
    }
    let cancelled = false;
    setStatus('loading');
    api.getPublicEmbedConfig(shareToken)
      .then((response) => {
        if (cancelled) return;
        setConfig(response.data);
        setStatus('ready');
      })
      .catch((error: unknown) => {
        if (cancelled) return;
        setErrorText((error as Error).message || '加载失败');
        setStatus('error');
      });
    return () => {
      cancelled = true;
    };
  }, [shareToken]);

  // 自动接续最近一个对话；没有对话时直接创建，点击图标即可输入
  useEffect(() => {
    if (status !== 'ready' || !config?.enabled || !shareToken) return;
    bootstrapChat(`${shareToken}|${sessionId}|${encryptedUser || ''}`, shareToken, sessionId, encryptedUser);
  }, [status, config?.enabled, shareToken, sessionId, encryptedUser]);

  const closePanel = useCallback(() => {
    if (!embedded) return;
    window.parent.postMessage({ type: 'bizagent:embed:close' }, parentOrigin || '*');
  }, [embedded, parentOrigin]);

  // 与加载器握手：告知已就绪，并响应关闭指令
  useEffect(() => {
    if (!embedded) return;
    window.parent.postMessage({ type: 'bizagent:embed:ready' }, parentOrigin || '*');
    const onMessage = (event: MessageEvent) => {
      const data = event.data;
      if (data && typeof data === 'object' && data.type === 'bizagent:embed:close') {
        closePanel();
      }
    };
    window.addEventListener('message', onMessage);
    return () => window.removeEventListener('message', onMessage);
  }, [embedded, parentOrigin, closePanel]);

  // iframe 内按 Esc 关闭面板（宿主页面的键盘事件不会传进来）
  useEffect(() => {
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') closePanel();
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [closePanel]);

  const handleNewConversation = async () => {
    const store = usePublicAgentStore.getState();
    if (store.isStreaming) return;
    await store.createConversation();
  };

  const accent = safeColor(config?.themeColor);
  const title = config?.title || config?.agentName || '智能助手';
  const shellStyle = { '--ba-accent': accent } as CSSProperties;

  const body = (
    <div className="flex h-full w-full flex-col overflow-hidden bg-white" style={shellStyle}>
      <header className="flex shrink-0 items-center gap-3 border-b border-gray-100 px-4 py-3">
        {config ? (
          <AgentMark config={config} accent={accent} size={36} />
        ) : (
          <div className="flex h-9 w-9 items-center justify-center rounded-xl bg-gray-100">
            <Bot size={20} className="text-gray-400" />
          </div>
        )}
        <div className="min-w-0 flex-1">
          <div className="truncate text-sm font-semibold text-gray-900">{title}</div>
          <div className="mt-0.5 flex items-center gap-1.5 text-[11px] text-gray-400">
            <span className="h-1.5 w-1.5 rounded-full bg-emerald-500" />
            在线
          </div>
        </div>
        <div className="flex shrink-0 items-center gap-1">
          <button
            type="button"
            onClick={handleNewConversation}
            className="flex h-8 w-8 items-center justify-center rounded-lg text-gray-400 transition-colors hover:bg-gray-100 hover:text-gray-700 cursor-pointer"
            aria-label="新建对话"
            title="新建对话"
          >
            <MessageSquarePlus size={17} />
          </button>
          {embedded && (
            <button
              type="button"
              onClick={closePanel}
              className="flex h-8 w-8 items-center justify-center rounded-lg text-gray-400 transition-colors hover:bg-gray-100 hover:text-gray-700 cursor-pointer"
              aria-label="关闭"
              title="关闭"
            >
              <X size={17} />
            </button>
          )}
        </div>
      </header>

      <div className="flex min-h-0 flex-1 flex-col">
        <AgentMessageList
          emptyState={
            config ? (
              <div className="mx-auto mt-8 max-w-[280px] text-center">
                <div className="mx-auto mb-3 flex justify-center">
                  <AgentMark config={config} accent={accent} size={52} />
                </div>
                <div className="text-base font-semibold text-gray-800">{title}</div>
                <p className="mt-2 whitespace-pre-wrap text-sm leading-relaxed text-gray-500">
                  {config.welcomeMessage}
                </p>
                {!encryptedUser && (
                  <p className="mt-3 text-[11px] leading-relaxed text-gray-400">
                    匿名体验：{config.maxAnonymousConversations} 个对话 / {config.maxAnonymousMessages} 条消息
                  </p>
                )}
              </div>
            ) : undefined
          }
        />
        <AgentChatInput />
        {config?.showBranding && (
          <div className="shrink-0 pb-2 text-center text-[10px] tracking-wide text-gray-300">
            Powered by BizAgent
          </div>
        )}
      </div>
    </div>
  );

  const previewWrapper = (content: ReactNode) => (
    <div className="flex min-h-screen items-center justify-center bg-slate-200/70 p-6">
      <div className="fixed left-4 top-4 rounded-full bg-white/80 px-3 py-1 text-xs text-gray-500 shadow-sm">
        嵌入组件预览
      </div>
      <div className="h-[640px] max-h-[calc(100vh-48px)] w-[400px] max-w-full overflow-hidden rounded-2xl border border-gray-200 bg-white shadow-2xl">
        {content}
      </div>
    </div>
  );

  let content: ReactNode;
  if (status === 'loading') {
    content = (
      <div className="flex h-full w-full flex-col items-center justify-center gap-3 bg-white text-gray-400">
        <Loader2 size={24} className="animate-spin" />
        <span className="text-sm">正在加载智能助手…</span>
      </div>
    );
  } else if (status === 'error') {
    content = (
      <div className="flex h-full w-full flex-col items-center justify-center gap-3 bg-white px-8 text-center">
        <AlertTriangle size={34} className="text-amber-400" />
        <div className="text-sm font-medium text-gray-700">无法打开智能助手</div>
        <div className="text-xs leading-relaxed text-gray-400">{errorText}</div>
      </div>
    );
  } else if (config && !config.enabled) {
    content = (
      <div className="flex h-full w-full flex-col items-center justify-center gap-3 bg-white px-8 text-center">
        <ShieldAlert size={34} className="text-gray-300" />
        <div className="text-sm font-medium text-gray-700">{config.message || '该智能体未开启网页嵌入'}</div>
        <div className="text-xs leading-relaxed text-gray-400">请联系智能体管理员开启嵌入入口</div>
      </div>
    );
  } else {
    content = body;
  }

  return isPreview ? previewWrapper(content) : <div className="h-screen w-full bg-white">{content}</div>;
}
