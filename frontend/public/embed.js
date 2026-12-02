/*!
 * BizAgent 网页嵌入加载器
 *
 * 用法：
 *   <script async src="https://your-bizagent/embed.js" data-agent="分享令牌"></script>
 *
 * 可选属性：
 *   data-user      外部系统传入的 AES 加密用户名（识别访客身份）
 *   data-open      "true" 时打开页面即展开聊天面板
 *   data-position  left / right（覆盖后台配置）
 *   data-color     #RRGGBB（覆盖后台配置）
 *   data-title     悬浮窗标题（覆盖后台配置）
 *   data-icon      emoji 或图片地址（覆盖后台配置）
 *
 * 暴露 window.BizAgentEmbed.open() / close() / toggle() / destroy()，
 * 便于业务系统用自己的按钮触发对话。
 */
(function () {
  'use strict';

  var script = document.currentScript;
  if (!script) {
    // 动态注入等场景下 currentScript 可能为空，退化到最后一个带 data-agent 的脚本
    var scripts = document.querySelectorAll('script[data-agent]');
    script = scripts.length ? scripts[scripts.length - 1] : null;
  }
  if (!script) {
    return;
  }

  var token = (script.getAttribute('data-agent') || '').trim();
  if (!token) {
    console.warn('[BizAgent] embed.js 缺少 data-agent 属性（智能体分享令牌）');
    return;
  }

  var instances = window.__bizAgentEmbeds = window.__bizAgentEmbeds || {};
  if (instances[token]) {
    return;
  }

  var baseUrl;
  try {
    baseUrl = new URL(script.src, window.location.href).origin;
  } catch (e) {
    baseUrl = window.location.origin;
  }

  var dataUser = script.getAttribute('data-user') || '';
  var overrides = {
    position: script.getAttribute('data-position') || '',
    color: script.getAttribute('data-color') || '',
    title: script.getAttribute('data-title') || '',
    icon: script.getAttribute('data-icon') || ''
  };

  var DEFAULT_ICON =
    '<svg viewBox="0 0 24 24" width="26" height="26" fill="none" aria-hidden="true">' +
    '<path d="M21 11.5a8.38 8.38 0 0 1-.9 3.8 8.5 8.5 0 0 1-7.6 4.7 8.38 8.38 0 0 1-3.8-.9L3 21l1.9-5.7a8.38 8.38 0 0 1-.9-3.8 8.5 8.5 0 0 1 4.7-7.6 8.38 8.38 0 0 1 3.8-.9h.5a8.48 8.48 0 0 1 8 8v.5z" ' +
    'stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"/></svg>';

  var CLOSE_ICON =
    '<svg viewBox="0 0 24 24" width="24" height="24" fill="none" aria-hidden="true">' +
    '<path d="M6 6l12 12M18 6L6 18" stroke="currentColor" stroke-width="2" stroke-linecap="round"/></svg>';

  var CSS =
    ':host { font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif; }' +
    '.ba-launcher { position: fixed; right: 20px; bottom: var(--ba-offset, 20px); z-index: 2147483001;' +
    ' width: 56px; height: 56px; padding: 0; border: 0; border-radius: 50%; background: #6366F1; color: #fff;' +
    ' display: flex; align-items: center; justify-content: center; cursor: pointer; line-height: 1;' +
    ' box-shadow: 0 10px 26px rgba(15, 23, 42, .28), 0 2px 6px rgba(15, 23, 42, .12);' +
    ' transition: transform .18s ease, box-shadow .18s ease; -webkit-tap-highlight-color: transparent; }' +
    '.ba-launcher:hover { transform: translateY(-2px); box-shadow: 0 14px 32px rgba(15, 23, 42, .34); }' +
    '.ba-launcher:active { transform: translateY(0) scale(.97); }' +
    '.ba-launcher:focus-visible { outline: 3px solid rgba(99, 102, 241, .4); outline-offset: 3px; }' +
    '.ba-launcher img { width: 30px; height: 30px; border-radius: 50%; object-fit: cover; display: block; }' +
    '.ba-emoji { font-size: 26px; line-height: 1; }' +
    ':host(.ba-left) .ba-launcher { left: 20px; right: auto; }' +
    '.ba-panel { position: fixed; right: 20px; bottom: calc(var(--ba-offset, 20px) + 72px); z-index: 2147483000;' +
    ' width: min(400px, calc(100vw - 32px)); height: min(640px, calc(100vh - var(--ba-offset, 20px) - 92px));' +
    ' height: min(640px, calc(100dvh - var(--ba-offset, 20px) - 92px));' +
    ' background: #fff; border: 1px solid rgba(15, 23, 42, .08); border-radius: 16px; overflow: hidden;' +
    ' box-shadow: 0 24px 64px rgba(15, 23, 42, .22), 0 2px 8px rgba(15, 23, 42, .08); }' +
    '.ba-panel[hidden] { display: none; }' +
    ':host(.ba-left) .ba-panel { left: 20px; right: auto; }' +
    '.ba-frame-wrap { position: relative; width: 100%; height: 100%; background: #fff; }' +
    '.ba-frame { width: 100%; height: 100%; border: 0; display: block; opacity: 0; transition: opacity .2s ease; }' +
    '.ba-frame.ba-ready { opacity: 1; }' +
    '.ba-skeleton { position: absolute; inset: 0; padding: 22px 18px; background: #fff; }' +
    '.ba-skeleton[hidden] { display: none; }' +
    '.ba-skeleton-bar { height: 12px; border-radius: 6px; background: #EEF2FF; margin-bottom: 14px; animation: ba-pulse 1.2s ease-in-out infinite; }' +
    '.ba-skeleton-bar:nth-child(1) { width: 46%; height: 18px; background: #E0E7FF; }' +
    '.ba-skeleton-bar:nth-child(2) { width: 82%; }' +
    '.ba-skeleton-bar:nth-child(3) { width: 64%; }' +
    '.ba-skeleton-bar:nth-child(4) { width: 74%; margin-top: 34px; }' +
    '@keyframes ba-pulse { 0%, 100% { opacity: 1; } 50% { opacity: .45; } }' +
    '@media (prefers-reduced-motion: reduce) { .ba-launcher, .ba-frame { transition: none; } .ba-skeleton-bar { animation: none; } }';

  var host = document.createElement('div');
  host.setAttribute('data-bizagent-embed', token);
  host.style.cssText = 'position:fixed;z-index:2147483000;bottom:0;right:0;width:0;height:0;--ba-offset:' +
    (20 + Object.keys(instances).length * 68) + 'px;';

  var root;
  try {
    root = host.attachShadow({ mode: 'open' });
  } catch (e) {
    console.warn('[BizAgent] 当前浏览器不支持 Shadow DOM，无法挂载嵌入入口');
    return;
  }

  var style = document.createElement('style');
  style.textContent = CSS;
  root.appendChild(style);

  var launcher = document.createElement('button');
  launcher.type = 'button';
  launcher.className = 'ba-launcher';
  launcher.setAttribute('aria-label', '打开智能助手');
  launcher.setAttribute('aria-expanded', 'false');
  launcher.innerHTML = DEFAULT_ICON;

  var panel = document.createElement('div');
  panel.className = 'ba-panel';
  panel.hidden = true;
  panel.setAttribute('role', 'dialog');
  panel.setAttribute('aria-label', '智能助手');

  var frameWrap = document.createElement('div');
  frameWrap.className = 'ba-frame-wrap';

  var skeleton = document.createElement('div');
  skeleton.className = 'ba-skeleton';
  skeleton.innerHTML =
    '<div class="ba-skeleton-bar"></div><div class="ba-skeleton-bar"></div>' +
    '<div class="ba-skeleton-bar"></div><div class="ba-skeleton-bar"></div>';

  var iframe = document.createElement('iframe');
  iframe.className = 'ba-frame';
  iframe.title = '智能助手';
  iframe.setAttribute('allow', 'clipboard-write');
  iframe.setAttribute('referrerpolicy', 'no-referrer');

  frameWrap.appendChild(skeleton);
  frameWrap.appendChild(iframe);
  panel.appendChild(frameWrap);
  root.appendChild(launcher);
  root.appendChild(panel);

  var config = null;
  var displayTitle = '智能助手';
  var isOpen = false;
  var mounted = true;

  function generateId() {
    try {
      if (window.crypto && typeof window.crypto.randomUUID === 'function') {
        return window.crypto.randomUUID();
      }
    } catch (e) { /* ignore */ }
    return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, function (c) {
      var r = (Math.random() * 16) | 0;
      var v = c === 'x' ? r : (r & 0x3) | 0x8;
      return v.toString(16);
    });
  }

  /*
   * 匿名会话标识放在宿主站点的 localStorage 中：
   * 每个站点、每个智能体独立计数，避免不同站点共用平台 iframe 的存储而互相挤占额度。
   */
  function getSessionId() {
    var key = 'bizagent_embed_sid_' + token;
    try {
      var existing = window.localStorage.getItem(key);
      if (existing) {
        return existing;
      }
      var created = generateId();
      window.localStorage.setItem(key, created);
      return created;
    } catch (e) {
      return generateId();
    }
  }

  var sessionId = getSessionId();

  function isUrlLike(value) {
    return /^(https?:)?\/\//i.test(value) || value.charAt(0) === '/' || /^data:image\//i.test(value);
  }

  function resolveUrl(value) {
    try {
      return new URL(value, baseUrl + '/').href;
    } catch (e) {
      return '';
    }
  }

  function normalizeColor(value) {
    return typeof value === 'string' && /^#[0-9a-fA-F]{6}$/.test(value) ? value : '#6366F1';
  }

  function paintIcon() {
    if (isOpen) {
      launcher.innerHTML = CLOSE_ICON;
      return;
    }
    var icon = overrides.icon || (config && config.icon) || '';
    var logo = (config && config.logo) || '';
    var candidate = icon || logo;
    if (candidate && isUrlLike(candidate)) {
      var url = resolveUrl(candidate);
      if (url) {
        var img = document.createElement('img');
        img.src = url;
        img.alt = '';
        img.loading = 'lazy';
        img.onerror = function () {
          launcher.innerHTML = DEFAULT_ICON;
        };
        launcher.innerHTML = '';
        launcher.appendChild(img);
        return;
      }
    }
    if (candidate) {
      var span = document.createElement('span');
      span.className = 'ba-emoji';
      span.textContent = candidate;
      launcher.innerHTML = '';
      launcher.appendChild(span);
      return;
    }
    launcher.innerHTML = DEFAULT_ICON;
  }

  function applyConfig() {
    displayTitle = overrides.title || (config && config.title) || (config && config.agentName) || '智能助手';
    var color = normalizeColor(overrides.color || (config && config.themeColor));
    var position = overrides.position || (config && config.position) || 'right';

    launcher.style.background = color;
    if (position === 'left') {
      host.classList.add('ba-left');
    } else {
      host.classList.remove('ba-left');
    }
    launcher.setAttribute('aria-label', (isOpen ? '关闭' : '打开') + displayTitle);
    launcher.title = displayTitle;
    panel.setAttribute('aria-label', displayTitle);
    iframe.title = displayTitle;
    paintIcon();
  }

  function buildFrameUrl() {
    var params = [];
    params.push('sid=' + encodeURIComponent(sessionId));
    if (dataUser) {
      params.push('user=' + encodeURIComponent(dataUser));
    }
    if (/^https?:$/.test(window.location.protocol)) {
      params.push('parentOrigin=' + encodeURIComponent(window.location.origin));
    }
    return baseUrl + '/embed/' + encodeURIComponent(token) + '?' + params.join('&');
  }

  function ensureFrame() {
    if (iframe.getAttribute('src')) {
      return;
    }
    iframe.addEventListener('load', function () {
      iframe.classList.add('ba-ready');
      skeleton.hidden = true;
      try {
        iframe.focus();
      } catch (e) { /* ignore */ }
    });
    iframe.src = buildFrameUrl();
  }

  function open() {
    if (!mounted || isOpen) {
      return;
    }
    isOpen = true;
    panel.hidden = false;
    launcher.setAttribute('aria-expanded', 'true');
    launcher.setAttribute('aria-label', '关闭' + displayTitle);
    paintIcon();
    ensureFrame();
    document.addEventListener('keydown', onKeyDown, true);
  }

  function close() {
    if (!mounted || !isOpen) {
      return;
    }
    isOpen = false;
    panel.hidden = true;
    launcher.setAttribute('aria-expanded', 'false');
    launcher.setAttribute('aria-label', '打开' + displayTitle);
    paintIcon();
    document.removeEventListener('keydown', onKeyDown, true);
  }

  function onKeyDown(event) {
    if (event.key === 'Escape') {
      close();
    }
  }

  function toggle() {
    if (isOpen) {
      close();
    } else {
      open();
    }
  }

  function remove() {
    if (!mounted) {
      return;
    }
    close();
    mounted = false;
    host.remove();
    window.removeEventListener('message', onMessage);
    delete instances[token];
  }

  function onMessage(event) {
    if (!iframe.contentWindow || event.source !== iframe.contentWindow) {
      return;
    }
    if (baseUrl && event.origin !== baseUrl) {
      return;
    }
    var data = event.data;
    if (data && typeof data === 'object' && data.type === 'bizagent:embed:close') {
      close();
    }
  }

  function loadConfig() {
    var url = baseUrl + '/api/agent/public/' + encodeURIComponent(token) + '/embed-config';
    window.fetch(url, {
      method: 'GET',
      mode: 'cors',
      credentials: 'omit',
      headers: { Accept: 'application/json' }
    }).then(function (response) {
      if (response.status === 403) {
        // 来源不在白名单：不渲染任何入口
        console.info('[BizAgent] 当前站点未被授权嵌入该智能体');
        remove();
        return null;
      }
      if (response.status >= 400 && response.status < 500) {
        // 令牌错误 / 智能体不存在：不渲染入口
        console.info('[BizAgent] 嵌入配置不可用（HTTP ' + response.status + '）');
        remove();
        return null;
      }
      if (!response.ok) {
        throw new Error('HTTP ' + response.status);
      }
      return response.json();
    }).then(function (payload) {
      var data = payload && payload.data;
      if (!data) {
        return;
      }
      if (!data.enabled) {
        console.info('[BizAgent] ' + (data.message || '该智能体未开启网页嵌入'));
        remove();
        return;
      }
      config = data;
      applyConfig();
    }).catch(function (error) {
      // 网络异常时保留默认外观，点击后由 iframe 页面展示具体错误
      console.warn('[BizAgent] 读取嵌入配置失败，使用默认外观', error);
      applyConfig();
    });
  }

  launcher.addEventListener('click', toggle);
  window.addEventListener('message', onMessage);

  instances[token] = {
    open: open,
    close: close,
    toggle: toggle,
    destroy: remove,
    agentToken: token
  };

  // 挂载前先准备默认外观，配置返回后仅替换图标 / 颜色，避免布局跳动
  applyConfig();

  function mount() {
    document.body.appendChild(host);
    loadConfig();
    if ((script.getAttribute('data-open') || '').toLowerCase() === 'true') {
      open();
    }
  }

  if (document.body) {
    mount();
  } else {
    document.addEventListener('DOMContentLoaded', mount, { once: true });
  }

  function pickInstance(tokenArg) {
    if (tokenArg && instances[tokenArg]) {
      return instances[tokenArg];
    }
    var keys = Object.keys(instances);
    if (keys.length === 1) {
      return instances[keys[0]];
    }
    return instances[token] || null;
  }

  if (!window.BizAgentEmbed) {
    window.BizAgentEmbed = {
      version: '1.0.0',
      open: function (tokenArg) {
        var instance = pickInstance(tokenArg);
        if (instance) {
          instance.open();
        }
      },
      close: function (tokenArg) {
        var instance = pickInstance(tokenArg);
        if (instance) {
          instance.close();
        }
      },
      toggle: function (tokenArg) {
        var instance = pickInstance(tokenArg);
        if (instance) {
          instance.toggle();
        }
      },
      destroy: function (tokenArg) {
        var instance = pickInstance(tokenArg);
        if (instance) {
          instance.destroy();
        }
      }
    };
  }
})();
