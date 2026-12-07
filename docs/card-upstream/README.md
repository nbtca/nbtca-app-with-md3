# Card 上游接口适配

以 nbtca/card 的 main 为来源，不维护服务端分支，不依赖 /native。当前官方认证为 Cloudflare Access / Logto 网页会话，CookieManager 保存会话；它与 App OAuth Token 相互独立。

上游尚无完整社员卡 JSON API，CardRepository 在客户端适配现有网页/HTTP 入口并验证结构、表单和提交结果。维护者以后提供结构化接口时，在这一层替换，不向 Card 增加 Android 专用路由。

- GET /login?next=/e：官方授权。
- GET /logout：退出当前 Cloudflare Access 和 Logto 网页会话，完成后回到 Card 首页。
- GET/POST /me：卡片及资料表单。
- GET /members、/members/{id}：列表和详情。
- GET /e、GET/POST /e/{slug}：活动和领券。
- GET /media/members/...：受保护图片。
- PUT /api/me/media?kind=background 或 portrait：multipart full、thumb。
- GET /api/pass?id=...：核销状态。
- POST /api/redeem：上游核销接口，App 尚无核销界面。

领券表单支持上游条件要求的 name、student_id、class_name、phone；未知字段或结构变更报兼容错误，服务端验证错误和未签发票券不能当作成功。

contract.json 固定已审阅的源码 commit/blob 哈希。Card upstream compatibility 工作流每天北京时间 09:00、手动触发和相关修改时检查差异。变更时 CI 失败并列出文件，不自动覆盖代码或部署服务端。

同步顺序：审阅上游差异 → 更新适配和固定样例测试 → 实机检查 → 更新基线。检查通过仅代表源码没有漂移，不等于所有业务已实测。不要只更新哈希消除失败。

维护者在 [nbtca-app#3](https://github.com/nbtca/nbtca-app/issues/3) 明确要求网页登录和 CF_Authorization Cookie；生产 main 不再提供 /native。此约定是当前适配依据。

### 上游 7617672 的兼容性审阅（Card #49–#53）

| 审阅文件 | 对 Android 契约的影响 |
| --- | --- |
| `src/components/EventList.astro`、`src/pages/e/index.astro` | 活动新增往期分区、`已结束` 状态和同日日期/时间换行；原有标题、活动详情路径、地点与票面节点保留。客户端分组解析，往期列表不覆盖近期空态；缩略票面允许空持有人。 |
| `src/cards/pass.ts`、`src/cards/passes/default.astro`、`src/pages/e/[slug]/index.astro` | 主办券新增 `data-state="host"` 以及对应文案，不再显示领券表单。原参与者表单、票券/签到数据及路线保持。主办券没有入场二维码，客户端不把主办券当作已领的参与者券；仅在有效全尺寸参与者票券的开放签到节点读取入场码。新增主办人列表和活动管理链接不属于客户端编辑流程。 |
| `src/pages/me.astro`、`src/components/PassShelf.astro` | 已登录的访客可读取自己的票夹，社员原有 `.card.full`、资料表单及提交确认保留。客户端只在匹配票夹结构时接受访客页，待入场及票根分别展示，不向访客提供资料编辑。票架组件新增监控，因客户端读取其分区、缩略票面及详情链接。 |
| `src/middleware.ts`、`src/layouts/Base.astro` | 网页头像统一指向 `/me`；Access / Logto 与 `CF_Authorization` 仍适用。访客不能编辑成员资料或调用 `/api/me` 媒体上传。解析器接受访客 GET 响应不等于接受编辑保存响应；客户端仍拒绝登录页、拒绝页及未知结构。 |
| `src/cards/MemberCard.astro`、`src/pages/members/[id].astro` | 新增主办统计与票根来源，上游自行计算会员勋章等级，既有名字、部门、角色、图片与 `.card.full` 选择器不变。Android 继续读取现有会员字段，不把统计或主办数据当作编辑授权。 |

回归样例覆盖访客空/有票、社员和授权/结构失败、近期与往期（含只有往期及无活动）、同日日期/场地和详情链接、主办券与参与者入场码。未使用真实账号验证生产登录。

MD3 additionally verifies guest wallet refresh after claiming and per-session cache separation.

### 上游 a00dfe5 的兼容性审阅

活动结束后，已入场票券的入场顺序与时间改由 `.act .issued .keepsake` 展示。Android 同时读取该节点和原有的 `.act .notice`，回归测试覆盖这两种页面。活动列表直接读取状态标签，可显示「今天 … 开场」和「进行中，… 结束」。详情页的地点链接、折叠日程、领券表单和登录链接仍匹配现有选择器。

会员卡、活动券和社员列表的样式变更，以及基础布局的分享元数据和网页应用图标，均未改变客户端读取的节点。有效票券的入场二维码仍取自开放签到区域的 SVG。

### 上游 6626de3 的兼容性审阅

社员墙仅调整样式，列表仍是 `main > ul[data-pluck]`，每项仍链接到 `/members/{id}`。Android 按该列表验证和展示社员卡，区分空列表与页面结构变化。

已登录但当前会话缺少社员角色时，上游会将 `/members` 重定向到 `/forbidden`。Android 的「重新授权」先访问官方 `/logout`，确认回到已退出的 Card 首页后再打开登录页。授权后重新请求原页面。

### 上游 a26f541 的兼容性审阅（Card #68）

`/me` 在有绑定吧唧时新增 `section[data-badges]`。已有社员卡、访客票夹、表单与保存确认结构不变；新增的 `/pair` 社员限制不影响 Android 使用的入口。网页保存或上传后依赖浏览器脚本生成并上传吧唧图包，原生 HTTP 提交不会运行这段脚本。

有绑定时，App 将装扮入口导向官方 `/me` 网页，继续由网页处理同步；浏览器可能需要单独登录。返回后可下拉刷新卡片。未绑定时保留原生编辑。开始原生保存前重新读取线上绑定状态；若期间绑定，不提交表单或图片并引导用户到网页。回归测试覆盖新面板与保存前拦截。真实绑定设备的同步仍需实机验证。
