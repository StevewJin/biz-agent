# Agent Web Embedding

**English** · [简体中文](embed-guide.zh-CN.md)

Embed a created agent into any business system or website as a floating chat widget. Visitors click the icon and chat in a panel without leaving the page or signing in (within the anonymous quota). Host systems can also pass an encrypted username so the agent recognizes the real user and bypasses the anonymous quota.

## 1. How it works

```
Host page
 ├─ <script src=".../embed.js" data-agent="<share-token>"></script>
 │    └─ GET /api/agent/public/{token}/embed-config    appearance + origin check
 ├─ Floating launcher (Shadow DOM, isolated from host CSS)
 └─ Click → iframe /embed/{token}?sid=...&user=...
      └─ Reuses /api/agent/public/** : create sessions, load messages, stream SSE replies
```

- Embedding does not copy agent configuration. It reuses the same anonymous share channel and the same skill-downgrade rules as the public share link.
- Each host site keeps its own session identifier in its own `localStorage` (`bizagent_embed_sid_<token>`), so quotas are isolated per site.
- The launcher and panel live in a Shadow DOM: host CSS cannot break the widget and the widget cannot pollute the host page.
- Closing the panel keeps the iframe alive, so an in-flight answer is not interrupted; reopen the panel to see the result.

## 2. Quick start

1. Open **Admin → Agents** and select the target agent.
2. Generate a share link under **Share & keys** (embedding uses the same share token).
3. In **Web embedding**, enable the floating chat entry and adjust title, welcome message, icon, theme color, and position.
4. Click **Save embed settings**, then copy the embed snippet.
5. Paste it before `</body>` on the host page:

```html
<script async src="https://bizagent.example.com/embed.js" data-agent="your-share-token"></script>
```

6. Reload the host page: a launcher appears in the chosen corner; click it to open the chat panel.
7. **Preview panel** opens `/embed/{token}?preview=1` so you can check the result without touching the host page.

> Upgrading an existing deployment: the visual upgrade wizard applies the new `ba_agent_embeds` migration; see [database-setup.md](database-setup.md). Running `backend/schema.sql` manually also creates the table.

## 3. Settings

| Setting | Description | Default |
|---|---|---|
| Enable floating chat | When off, the loader renders nothing and already-embedded pages hide automatically | Off |
| Panel title | Header title and the launcher's accessible label | Agent name |
| Welcome message | Shown when the panel opens with no messages | `Hi, I'm "<agent name>". How can I help?` |
| Icon | Emoji (e.g. `🤖`) or image URL; falls back to the agent logo, then the platform icon | Empty |
| Theme color | `#RRGGBB`, used by the launcher and the input accent | `#6366F1` |
| Position | `right` / `left` | Bottom-right |
| Allowed origins | Empty means any site; rules in section 5 | Empty |
| Show branding | Render `Powered by BizAgent` at the bottom of the panel | On |

## 4. Identifying host-system users

By default an embedded visitor is anonymous and bound by the platform share quota (currently **1 conversation / 3 messages**). To pass the host system's signed-in user, add `data-user` to the script tag:

```html
<script async src="https://bizagent.example.com/embed.js"
        data-agent="your-share-token"
        data-user="AES-encrypted username"></script>
```

Encryption uses the **AES key** shown on the agent detail page (64 hex characters = 32 bytes) and matches the platform implementation:

- Algorithm: `AES-256-GCM`
- IV: 12 random bytes
- Output: `Base64URL( IV || ciphertext || GCM tag )`, without `=` padding

Node.js example:

```js
const crypto = require('crypto');

function encryptUsername(username, hexKey) {
  const key = Buffer.from(hexKey, 'hex');
  const iv = crypto.randomBytes(12);
  const cipher = crypto.createCipheriv('aes-256-gcm', key, iv);
  const encrypted = Buffer.concat([cipher.update(username, 'utf8'), cipher.final()]);
  const tag = cipher.getAuthTag(); // Java's doFinal appends the tag to the ciphertext
  return Buffer.concat([iv, encrypted, tag]).toString('base64url');
}

const dataUser = encryptUsername('zhangsan', 'the 64-char hex AES key from the admin console');
```

Once decrypted, that user is not subject to the anonymous quota and is recorded in share sessions under the real username. Notes:

- `data-user` appears in the iframe URL, so the host page can see the ciphertext; it cannot recover the username without the AES key.
- Keep the AES key on the host system's server, never in a browser page.
- Rotating the AES key invalidates old ciphertext; update the host system's configuration accordingly.

## 5. Allowed origins

Empty means any site may embed the agent. To restrict sources, enter rules separated by commas or newlines:

| Rule | Matches |
|---|---|
| `*` | Any origin (same as empty) |
| `app.example.com` | Any scheme, any port |
| `https://app.example.com` | `https` on the default port only |
| `http://localhost:3000` | Exactly that scheme and port |
| `*.example.com` | `example.com` and all of its subdomains, any scheme and port |

Rules are validated on save; invalid entries are rejected. Enforcement happens at two layers:

1. **API**: `GET /api/agent/public/{token}/embed-config` checks the request `Origin` and returns `403` when it is not allowed, so the loader renders nothing.
2. **Browser**: `/embed/{token}` responds with `Content-Security-Policy: frame-ancestors ...`, so browsers refuse to frame the panel on unauthorized sites. When embedding is disabled, the page responds with `frame-ancestors 'none'`.

> A non-browser client can forge `Origin`; the allow-list mainly reduces the risk of a leaked share token being reused elsewhere. The share token itself remains the access credential — treat it like a password. Regenerate it under **Share & keys** to invalidate old links and snippets immediately.

## 6. Programmatic control

The loader exposes `window.BizAgentEmbed` so the host system can drive the panel with its own buttons:

```html
<button onclick="BizAgentEmbed.open()">Ask the assistant</button>
<button onclick="BizAgentEmbed.close()">Close</button>
```

| Method | Description |
|---|---|
| `BizAgentEmbed.open(token?)` | Open the panel |
| `BizAgentEmbed.close(token?)` | Close the panel (the iframe stays alive) |
| `BizAgentEmbed.toggle(token?)` | Toggle the panel |
| `BizAgentEmbed.destroy(token?)` | Remove the launcher and release listeners |

If the page embeds a single agent, `token` may be omitted. When embedding multiple agents on one page, pass each share token explicitly. Add `data-open="true"` to the script tag to open the panel automatically after page load.

## 7. Loader attributes

| Attribute | Description |
|---|---|
| `data-agent` | **Required**, the agent share token |
| `data-user` | Optional, AES-encrypted external username |
| `data-open` | `true` opens the panel after page load |
| `data-position` | `left` / `right`, overrides the server setting |
| `data-color` | `#RRGGBB`, overrides the theme color |
| `data-title` | Overrides the panel title |
| `data-icon` | Overrides the icon (emoji or image URL) |

## 8. Security and limits

- The share token is the access credential. Embedding is no more permissive than the public share link: the same anonymous quota and skill-downgrade rules apply.
- Anonymous identity is scoped to "host site + share token"; clearing browser storage starts a new anonymous identity.
- The host page's CSP must allow the platform origin for `script-src` (load `embed.js`), `connect-src` (fetch the embed config), and `frame-src` (render the chat panel).
- If BizAgent is served over HTTPS, the host page must use HTTPS too, otherwise the browser blocks mixed content.
- A reverse proxy must forward `/embed.js`, `/embed/**`, and `/api/agent/public/**`, and preserve the `Origin` header.
- The panel is an isolated iframe and does not share the host page's login state; pass `data-user` (section 4) when user identity matters.

## 9. Troubleshooting

| Symptom | Check |
|---|---|
| No launcher | Is embedding enabled? Is the token correct? Does the console show `403` (origin not allowed) or `404` (`embed.js` not deployed)? |
| Launcher shows, panel is blank | Host CSP blocking `frame-src`; `/embed/**` not forwarded by the reverse proxy |
| Clicking does nothing | Console errors; another global script overwriting `window.BizAgentEmbed` |
| Settings changes not visible | The config endpoint is `no-store` and `embed.js` is `no-cache`; hard-refresh once and confirm the save succeeded |
| Quota exhausted | The anonymous visitor hit the share quota; pass `data-user`, or verify in another browser |
| Visual glitches | The widget is inside a Shadow DOM and immune to host CSS; if it still misbehaves, check whether the host sets `transform` on `<body>` (this breaks `position: fixed`) |

## 10. Implementation map

| File | Purpose |
|---|---|
| `frontend/public/embed.js` | Launcher: Shadow DOM icon, iframe panel, `postMessage` handshake, programmatic API |
| `frontend/src/pages/EmbedChatPage.tsx` | Chat panel page (`/embed/:shareToken`), resumes the latest conversation |
| `backend/.../entity/AgentEmbed.java` | Embed config entity (`ba_agent_embeds`) |
| `backend/.../service/embed/AgentEmbedService.java` | Read/save config, public config, CSP policy |
| `backend/.../service/embed/EmbedOriginPolicy.java` | Origin allow-list parsing, matching, `frame-ancestors` generation |
| `backend/.../config/EmbedFramePolicyFilter.java` | Sets `X-Frame-Options` / `CSP frame-ancestors` per path |
| `backend/.../controller/AgentPublicController.java` | `GET /api/agent/public/{token}/embed-config` |
| `backend/.../controller/AgentController.java` | `GET/PUT /api/agents/{id}/embed` |
