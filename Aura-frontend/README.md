# Aura Frontend

Aura 智能体工作台的前端，纯前端工程，独立于后端，通过 HTTP 接口与 Java 后端（`Aura-backend-server`，端口 8001）通信。

## 技术栈

- Vue 3 + TypeScript + Vite 5
- Pinia（状态）、Vue Router 4（路由）、Axios（请求）
- Tailwind CSS 3（样式，暖色单色系设计系统）
- marked + DOMPurify（Markdown 渲染与消毒）
- 自定义线性 SVG 图标（无第三方图标库依赖）

## 目录结构

```
src/
  api/            # 请求层：config / http / sse / 各模块接口
  components/     # ui/ 基础组件、layout/ 布局、chat/ 对话组件
  constants/      # 枚举与导航配置
  stores/         # pinia：auth / toast / notification
  styles/         # main.css（Tailwind + 组件类）
  types/          # 与后端实体对应的类型
  utils/          # format / asset
  views/          # 页面：auth / chat / agent / kb / workspace / notification / feedback / profile / admin
  router/         # 路由与鉴权守卫
```

## 快速开始

```bash
npm install
npm run dev        # 构建并用 Nginx 启动前端，端口 80（http://localhost/）
npm run build      # 仅生产构建（vite build）
npm run nginx:stop    # 停止 Nginx
npm run nginx:reload  # 重载 Nginx 配置

# 如需 Vite 开发服务器（热更新，端口 5280）：
npm run dev:vite
npm run preview       # 预览构建产物
```

> `npm run dev` 会先执行 `npm run build` 生成最新 `dist/`，再启动本机 `C:\nginx` 托管静态文件并代理 `/aura/**` 到后端。若修改源码，需重新执行 `npm run dev`（或 `npm run build` 后 `npm run nginx:reload`）才能生效。

## 环境与代理

- 后端 Java：`http://localhost:8001`，context-path 为 `/aura`
- 前端开发环境通过 Vite 代理将 `/aura/**` 转发到 `localhost:8001`（见 `vite.config.ts`），同时覆盖接口与静态资源（`/aura/uploads/**`）
- API 基础路径由 `.env` 的 `VITE_API_BASE` 控制，生产环境保持 `/aura` 即可（同源）

## Nginx 生产部署（后端代码不动）

生产环境不再依赖 Vite 代理：Nginx 直接托管 `dist/`，并把 `/aura/**` 同源代理到 Java 后端。后端仍监听 `8001`，无需任何改动。

```bash
npm run build
```

**本地 Nginx**

```bash
# 1. 将构建产物放到 /usr/share/nginx/html（或与配置中 root 一致）
# 2. 复制配置并按实际路径修改 root / proxy_pass
cp nginx/aura.conf /etc/nginx/conf.d/aura.conf
nginx -t && systemctl reload nginx
```

**Docker**

```bash
docker build -t aura-frontend .
# 后端在宿主机时（Linux 需 --add-host=host.docker.internal:host-gateway）
docker run --rm -p 8080:80 \
  -e BACKEND_UPSTREAM=host.docker.internal:8001 \
  --add-host=host.docker.internal:host-gateway \
  aura-frontend
```

若后端与前端同处一个 Docker 网络，把 `BACKEND_UPSTREAM` 改为后端服务名（默认 `aura-backend-server:8001`）。

配置要点：

- `/aura/**` → `http://127.0.0.1:8001`（Docker 中为 `${BACKEND_UPSTREAM}`），`proxy_pass` 末尾不带 `/`，保留 `/aura` 前缀
- 关闭 `proxy_buffering`，保证 SSE 流式输出实时到达前端
- `client_max_body_size 600m`，覆盖 500MB 文档上传
- `/assets/` 长缓存，`index.html` 不缓存，Vue Router history 模式回退到 `index.html`

## 关键约定

### 鉴权

- 登录成功返回 `data.token`（Sa-Token 值），前端存于 `localStorage`（key `aura_token`）
- 所有请求统一在请求头携带 `satoken: <token>`（见 `api/http.ts`）
- 401 时自动清除 token 并跳转登录

### 响应包装

后端统一返回 `Result<T> = { code, msg, data }`，`code === 200` 表示成功。Axios 拦截器已统一解包与错误提示，业务代码直接：

```ts
const { data } = await agentApi.list()
// data 为 Result<Page<Agent>>，data.data 为业务数据
```

### 流式对话（SSE）

对话接口是 **POST 返回的 SSE**，不能用原生 `EventSource`，故用 `fetch` 流式解析（见 `api/sse.ts`）。

- 发消息：`POST /chat/send/{agentId}`，body `{ humanContent, enableWebSearch }`
- 工具调用中断续接：`POST /chat/tool_allow/{agentId}`，body `{ choice, edition, enableWebSearch }`
- Python 产出 `data: <text>` / `event: interrupt` + `data: <json>`；Java 用 `SseEmitter` 转发会二次包裹一层 `data:`，前端解析器已做去前缀容错
- 后端不发显式 `done` 事件，流关闭即视为结束

## 设计系统

采用「克制的极简 + 编辑排版」风格：暖色单色系（`#F7F6F3` 画布 / `#FFFFFF` 表面 / `#111111` 墨色 / `#787774` 次级），仅以灰调柔色表达语义（红/蓝/绿/黄），无渐变、无重阴影、无 emoji、系统字体优先。

响应式：

- 桌面（`md+`）：左侧 240px 固定侧栏 + 顶栏
- 移动：底部标签栏 + 顶栏（品牌 + 通知 + 用户菜单）

## 已知限制 / 说明

前后端已完成联调，以下为当前实现的有意取舍或已知限制：

1. **管理后台「用户管理」按 ID 操作**：`SysUserController` 未提供分页用户列表接口，`AdminUserView` 采用「输入用户 ID 查询 → 封禁 / 延长封禁 / 解封」的交互。
2. **知识库 `status` 语义**：逻辑删除后的状态值未在前后端完全约定，列表页未强依赖该字段。

其余 DTO 字段语义已与后端核对对齐：`SetRoleDto` 为 `workspaceId/memberId/setRole`，`AiImageDto` 为 `imageName/isSaved`，`BanUserDto` 的 `type` 为「1 封禁 / 2 延长」、`banTime` 为空表示永久封禁，`UpdateKnowledgeBaseDto` 为 `kbId + type('name'|'description') + name/description`（`/kb/update/my` 与 `/kb/update/team` 同契约）。
