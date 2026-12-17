# 智能体网页嵌入

[English](embed-guide.md) · **简体中文**

把已创建的智能体以悬浮图标嵌入任意业务系统或网站。访客点击图标后，浮层内直接对话：不需要跳转页面，也不需要先登录（在匿名额度内）。宿主系统还可以传入加密后的用户名，让智能体识别真实用户并跳过匿名额度。

## 一、工作方式

```
宿主页面
 ├─ <script src=".../embed.js" data-agent="<分享令牌>"></script>
 │    └─ GET /api/agent/public/{token}/embed-config    读取外观 + 校验来源
 ├─ 悬浮图标（Shadow DOM，样式与宿主页面隔离）
 └─ 点击 → iframe /embed/{token}?sid=...&user=...
      └─ 复用 /api/agent/public/**：创建会话、加载消息、SSE 流式回复
```

- 嵌入不会复制智能体配置，仍然走「分享链接」的匿名访问通道与技能降级规则。
- 每个宿主站点在自身的 `localStorage` 中保存会话标识（`bizagent_embed_sid_<token>`），不同站点互不影响。
- 悬浮图标与面板都渲染在 Shadow DOM 中，既不会被宿主 CSS 覆盖，也不会污染宿主页面。
- 面板关闭后 iframe 仍然保留，正在生成的回复不会中断，再次打开即可看到结果。

## 二、快速开始

1. 进入 **管理后台 → 智能体**，打开目标智能体详情。
2. 在「分享与密钥」中生成分享链接（嵌入依赖同一个分享令牌）。
3. 在「网页嵌入」中勾选 **启用悬浮聊天入口**，按需调整标题、欢迎语、图标、主题色、位置。
4. 点击 **保存嵌入设置**，然后复制嵌入代码。
5. 把代码粘贴到目标页面 `</body>` 之前：

```html
<script async src="https://bizagent.example.com/embed.js" data-agent="你的分享令牌"></script>
```

6. 刷新目标页面，右下角会出现悬浮图标；点击即可展开对话。
7. 后台的「预览面板」会打开 `/embed/{token}?preview=1`，可以在不修改宿主页面的情况下检查效果。

> 升级已有部署时，可视化升级向导会自动创建新表 `ba_agent_embeds`，详见 [database-setup.zh-CN.md](database-setup.zh-CN.md)；手工执行 `backend/schema.sql` 同样可以建表。

## 三、配置项

| 配置 | 说明 | 默认 |
|---|---|---|
| 启用悬浮聊天入口 | 关闭后加载器不渲染图标，已嵌入页面也会自动隐藏 | 关闭 |
| 悬浮窗标题 | 面板头部与图标的无障碍标签 | 智能体名称 |
| 欢迎语 | 面板打开且还没有消息时展示 | `你好，我是「智能体名称」，有什么可以帮你？` |
| 图标 | emoji（如 `🤖`）或图片地址；留空时使用智能体 logo，再回退到平台默认图标 | 空 |
| 主题色 | `#RRGGBB`，用于悬浮按钮与输入框强调色 | `#6366F1` |
| 悬浮位置 | `right`（右下角）/ `left`（左下角） | 右下角 |
| 允许嵌入的域名 | 留空表示任意站点；规则见第五节 | 空 |
| 显示品牌标识 | 在面板底部展示 `Powered by BizAgent` | 开启 |

## 四、识别宿主系统的用户

默认情况下，嵌入访客是匿名身份，受平台分享额度限制（当前为 **1 个对话 / 3 条消息**）。如果宿主系统希望传入自己的登录用户，在脚本标签上追加 `data-user`：

```html
<script async src="https://bizagent.example.com/embed.js"
        data-agent="你的分享令牌"
        data-user="AES 加密后的用户名"></script>
```

加密使用智能体详情页中的 **AES 密钥**（64 位 hex，对应 32 字节），算法与平台一致：

- 算法：`AES-256-GCM`
- IV：12 字节随机数
- 输出：`Base64URL( IV || 密文 || GCM tag )`，去掉 `=` 填充

Node.js 示例：

```js
const crypto = require('crypto');

function encryptUsername(username, hexKey) {
  const key = Buffer.from(hexKey, 'hex');
  const iv = crypto.randomBytes(12);
  const cipher = crypto.createCipheriv('aes-256-gcm', key, iv);
  const encrypted = Buffer.concat([cipher.update(username, 'utf8'), cipher.final()]);
  const tag = cipher.getAuthTag(); // Java 的 doFinal 会把 tag 拼在密文之后
  return Buffer.concat([iv, encrypted, tag]).toString('base64url');
}

const dataUser = encryptUsername('zhangsan', '后台生成的 64 位 hex AES 密钥');
```

解密成功后，该用户在嵌入入口中不受匿名额度限制，同时会以真实用户名记录在分享会话中。注意：

- `data-user` 会出现在 iframe 的 URL 中，属于「可被宿主页面看到」的信息，但普通人无法从密文还原用户名。
- AES 密钥只应保存在宿主系统的服务端，不要把密钥写进前端页面。
- 更换 AES 密钥后，旧密文会失效，需要同步更新宿主系统的配置。

## 五、允许嵌入的域名

留空表示任何站点都可以嵌入。需要限制来源时，填写逗号或换行分隔的规则：

| 规则 | 匹配范围 |
|---|---|
| `*` | 任意来源（等同于留空） |
| `app.example.com` | 任意协议、任意端口 |
| `https://app.example.com` | 仅 `https` 默认端口 |
| `http://localhost:3000` | 仅指定的协议与端口 |
| `*.example.com` | `example.com` 及其所有子域名，任意协议与端口 |

保存时会校验格式，非法规则直接拒绝。限制会在两个层面生效：

1. **接口层**：`GET /api/agent/public/{token}/embed-config` 检查请求的 `Origin`，不在白名单时返回 `403`，加载器不会渲染图标。
2. **浏览器层**：`/embed/{token}` 页面返回 `Content-Security-Policy: frame-ancestors ...`，由浏览器阻止未被授权的站点嵌套聊天面板。关闭嵌入时该页面返回 `frame-ancestors 'none'`。

> `Origin` 对非浏览器客户端可以被伪造，域名白名单主要用于降低分享令牌被复用的风险。真正的访问凭证仍然是分享令牌本身，请像对待密码一样保管它；泄露后可在「分享与密钥」中重新生成，旧链接与旧嵌入代码会立即失效。

## 六、程序化控制

加载器暴露了 `window.BizAgentEmbed`，可以用宿主系统自己的按钮控制面板：

```html
<button onclick="BizAgentEmbed.open()">咨询智能助手</button>
<button onclick="BizAgentEmbed.close()">收起</button>
```

| 方法 | 说明 |
|---|---|
| `BizAgentEmbed.open(token?)` | 展开面板 |
| `BizAgentEmbed.close(token?)` | 收起面板（iframe 保留） |
| `BizAgentEmbed.toggle(token?)` | 切换展开状态 |
| `BizAgentEmbed.destroy(token?)` | 移除悬浮入口并释放事件监听 |

页面上只嵌入一个智能体时方法可以省略 `token`；同一页面嵌入多个智能体时需要传入各自的分享令牌。脚本标签加上 `data-open="true"` 可以在页面加载后自动展开面板。

## 七、加载器可选属性

| 属性 | 说明 |
|---|---|
| `data-agent` | **必填**，智能体分享令牌 |
| `data-user` | 可选，AES 加密后的外部用户名 |
| `data-open` | `true` 时页面加载后自动展开 |
| `data-position` | `left` / `right`，覆盖后台配置 |
| `data-color` | `#RRGGBB`，覆盖后台主题色 |
| `data-title` | 覆盖悬浮窗标题 |
| `data-icon` | 覆盖图标（emoji 或图片地址） |

## 八、安全与限制

- 分享令牌即访问凭证；嵌入并不比公开分享链接更宽松，同样受匿名额度与技能降级约束。
- 匿名标识按「宿主站点 + 分享令牌」隔离，清除浏览器存储后会重新计数。
- 宿主站点的 CSP 需要放行平台地址：`script-src`（加载 `embed.js`）、`connect-src`（读取嵌入配置）、`frame-src`（渲染聊天面板）。
- 如果 BizAgent 使用 HTTPS，宿主页面必须同样使用 HTTPS，否则浏览器会拦截混合内容。
- 反向代理需要正确转发 `/embed.js`、`/embed/**` 与 `/api/agent/public/**`，并保留 `Origin` 请求头。
- 嵌入面板是独立的 iframe，不共享宿主页面的登录态；需要用户身份时使用第四节的方式传入。

## 九、排错

| 现象 | 排查方向 |
|---|---|
| 图标不出现 | 后台是否启用；令牌是否正确；浏览器控制台是否有 `403`（来源不在白名单）或 `404`（`embed.js` 未部署） |
| 图标出现但面板空白 | 宿主 CSP 是否拦截了 `frame-src`；`/embed/**` 是否被反向代理正确转发 |
| 点击无反应 | 控制台是否报错；是否有其它全局脚本覆盖了 `window.BizAgentEmbed` |
| 修改配置后未生效 | 配置接口为 `no-store`、`embed.js` 为 `no-cache`，强刷一次即可；确认保存成功 |
| 提示额度已用完 | 匿名访客达到分享额度；由宿主系统传入 `data-user`，或更换浏览器验证 |
| 界面样式异常 | 图标/面板在 Shadow DOM 内，不受宿主 CSS 影响；仍异常时检查宿主是否改写了 `<body>` 的 `transform`（会影响 `position: fixed`） |

## 十、实现位置

| 文件 | 作用 |
|---|---|
| `frontend/public/embed.js` | 悬浮加载器：Shadow DOM 图标、iframe 面板、`postMessage` 通信、程序化 API |
| `frontend/src/pages/EmbedChatPage.tsx` | 聊天面板页面（`/embed/:shareToken`），自动接续最近对话 |
| `backend/.../entity/AgentEmbed.java` | 嵌入配置实体（`ba_agent_embeds`） |
| `backend/.../service/embed/AgentEmbedService.java` | 配置读取/保存、公开配置、CSP 策略 |
| `backend/.../service/embed/EmbedOriginPolicy.java` | 域名白名单解析、匹配与 `frame-ancestors` 生成 |
| `backend/.../config/EmbedFramePolicyFilter.java` | 按路径设置 `X-Frame-Options` / `CSP frame-ancestors` |
| `backend/.../controller/AgentPublicController.java` | `GET /api/agent/public/{token}/embed-config` |
| `backend/.../controller/AgentController.java` | `GET/PUT /api/agents/{id}/embed` |
