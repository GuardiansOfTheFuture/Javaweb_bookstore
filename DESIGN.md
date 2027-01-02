---
version: alpha
name: Zhijian-Bookstore-design
description: 纸间书店设计规范。淘宝京东电商结构（商品流密度、三栏详情、价格层级）+ 默认深色沉浸（浩哥 2026-12-31 选定 D 深色沉浸书房风 + F3 蓝黑商品网格：蓝黑墨黑画布、深蓝黑卡面、钢蓝灰次级、冷青蓝试读、封面唯一彩色、不要红色）+ 液态玻璃（控制中心式大圆角磨砂）与纸间双页 Logo。浅色为手动切换保留档。参照 Apple 留白层级、Stripe/Linear 克制组件（经 VoltAgent/awesome-design-md 第三方分析借鉴结构与数值逻辑，不照抄品牌资产），密度分区：门面疏、交易密。
colors:
  primary: "#151618"
  primary-hover: "#3C5A6B"
  primary-soft: "#E8EEF2"
  preview: "#0E7C86"
  preview-soft: "#E6F5F6"
  ink: "#1F2329"
  ink-secondary: "#3C4449"
  ink-muted: "#646A73"
  canvas: "#F5F6F8"
  surface: "#FFFFFF"
  surface-soft: "#F3F4F6"
  hairline: "#E5E7EB"
  hairline-soft: "#EEF0F2"
  logo-stroke: "#232A31"
  logo-inner: "#7FA3B5"
typography:
  display: { fontSize: 28px, fontWeight: 600, lineHeight: 1.2, letterSpacing: -0.02em }
  section-title: { fontSize: 20px, fontWeight: 600, lineHeight: 1.3, letterSpacing: -0.01em }
  page-title: { fontSize: 20px, fontWeight: 600, lineHeight: 1.3 }
  body: { fontSize: 14px, fontWeight: 400, lineHeight: 1.6 }
  book-title: { fontSize: 14px, fontWeight: 500, lineHeight: 1.45 }
  caption: { fontSize: 12px, fontWeight: 400, lineHeight: 1.5 }
  price: { fontSize: 22px, fontWeight: 700, lineHeight: 1, fontFeature: tnum }
  metric: { fontSize: 24px, fontWeight: 600, lineHeight: 1.1, fontFeature: tnum }
rounded:
  xs: 4px
  sm: 6px
  md: 8px
  lg: 12px
  xl: 16px
  pill: 999px
spacing:
  xs: 4px
  sm: 8px
  md: 12px
  lg: 16px
  xl: 24px
  section: 40px
  section-lg: 48px
components:
  button-primary: { backgroundColor: "{colors.primary}", textColor: "#FFFFFF", rounded: "{rounded.md}", padding: 10px 20px }
  button-ghost: { backgroundColor: "{colors.surface}", textColor: "{colors.ink}", rounded: "{rounded.md}", padding: 10px 20px }
  input: { backgroundColor: "{colors.surface}", rounded: "{rounded.md}", padding: 12px 16px }
  product-card: { backgroundColor: "{colors.surface}", rounded: "{rounded.lg}", padding: 12px }
  filter-chip: { rounded: "{rounded.sm}", padding: 4px 10px }
---

# 纸间书店 DESIGN.md

开发前先读本文件。AGENTS.md 管怎么建，本文件管长什么样。每次被浩哥纠正的设计点写回这里。

## Overview

纸间书店是电商站，不是落地页：商店负责卖货，后台负责干活。首屏 3 秒说清这是什么书店、主打什么、下一步点哪；文案大白话，不编造销量/评价/库存/促销/支付运费退换规则，缺真实数据就留空或明示状态。

视觉定调（2026-12-31 浩哥选定并说「改吧改吧」，覆盖此前浅色默认）：**默认深色沉浸**——D 深色沉浸书房风 + F3 蓝黑商品网格，画布蓝黑墨黑 `#070B12`、卡面深蓝黑 `#101722`、钢蓝灰次级、冷青蓝试读点缀、价格冷白大数字、主钮冷白底墨黑字、**封面是唯一彩色**；**不要红色配色（浩哥 2026-12-29 定版）**。浅色（画布 `#F5F6F8`、白卡、墨色 `#1F2329`）保留为手动切换档，用户切浅色后尊重其选择（theme-init.js 仅 saved==='light' 才浅色）。参考图只借结构气质不抄图。参照 Apple 的留白层级与单强调色纪律、Stripe 的克制组件与等宽数字、Linear 的表面阶梯与 8px 圆角（借鉴来源 VoltAgent/awesome-design-md 第三方分析，只借结构与数值逻辑，不照抄品牌资产/字体/商标）。密度分区：门面层（轮播/专题）疏，交易层（商品流/详情购买区/后台）密——信息量靠网格与字阶分层，不靠缩小字号和加框。

浩哥去 AI 味三条（最高优先）：
1. 删死板分割线和乱框，间距留白拉大——区块靠留白与底色交替分区，不靠 1px 边框+圆角+阴影。
2. 砍满屏杂乱小字和红绿大标签，只留核心大数字——价格/评分/指标放大，次要信息纯文字或删，同一信息不重复标注。
3. 侧边栏折叠分组，卡片对齐收紧不挤——后台左侧栏分组可折叠，列表紧凑行整表一容器。

## Colors

- **主色墨黑**：`#151618` 做价格大数字、主 CTA（胶囊）、选中下划线；强调钢蓝灰 `#3C5A6B` 只 hover/点缀。**全站禁用红色配色**（含价格/标签/角标/选中）；错误提示不用红——深灰玻璃胶囊+文案语义。分类/库存/评分冷灰文字，不满屏彩色标签。
- 试读冷青蓝 `#0E7C86` 只用于试读入口，与购买动作区分。
- 表面阶梯（Linear 光面版）：画布冷灰 → 卡片白 → 悬停/选中深一阶，配 1px hairline `#E5E7EB`；层级靠明度差，不靠阴影堆料。
- 深色模式（默认，2026-12-31 定版）：画布 `#070B12`、卡面 `#101722`、hairline `#223044`、次级文字 `#A7B4C4`；价格冷白 `#F2F6FA`、主 CTA 冷白底 `#EDF2F7` + 墨黑字 `#0A1018`、试读字 `#6FD3DE`。对比度实算：正文/画布 17.5、正文/卡面 16.0、次级/卡面 8.5、价格/卡面 16.6、主钮 17.0、试读字/卡面 10.3，均 ≥4.5:1，不灰上加灰。库存纯文字语义、错误深灰玻璃胶囊不用红。
- 组件不写裸 hex，用语义 token（`--brand`/`--on-brand`/`--ink`/`--line` 等 CSS 变量）。

## Typography

- 字阶拉开：价格 22px/700 等宽数字（tabular-nums）是商品卡主角；书名 14px/500 两行截断；作者/分类/库存 12px 冷灰；10–11px 只留页脚法务，不进商品卡。
- 页面标题 20px/600 无衬线；衬线（font-display）只留 Logo、书名展示、价格大数字。禁英文 eyebrow 眉题+大标题+说明小字三件套，禁标题单字上色、全大写标签。
- 评价均分、后台指标用大数字（24px+）撑场面，标签 12px。

## Layout

- 容器 1200–1280px；商品网格桌面 5–6 列、gutter 12–16px、卡内 padding 12px；移动双列。
- Section 间距 40–48px，标题下 16px；门面层标题上方留足空气，交易层收紧。
- 详情三栏（封面/购买区/同类推荐）gap 24px 用留白代替框线，只保留购买区一张卡；下吸顶 Tab。
- 价格与条款放一起，控件与结果放一起；筛选即时反馈，筛选签选中只墨黑字+墨黑下划线。

## Elevation & Depth

- 卡片默认无阴影（Apple 纪律：唯一阴影给产品图——书封一道柔影）；hover 只边框变钢蓝灰，不上浮弹跳。
- **流动纹理渐变（浩哥 2026-12-30 参考图定版）**：冷蓝青+墨黑+钢蓝的缓慢流动大面（CSS 动画渐变网格（大色团 blur 84 融合）+ 双丝绸亮带弯折（高光脊）+ 深邃暗角 + SVG turbulence 细颗粒噪点 + 斜向柔光带，24–32s 缓慢漂移弯折，`prefers-reduced-motion` 静止），玻璃卡浮于其上、大圆角 28px、黑胶囊按钮。**例外边界**：流动只做大胆面两处——首页轮播背景（封面同图模糊低透明度 luminosity 融入保书的身份）与认证面（登录/注册同属一面，2026-12-30 注册并入，AuthShell 共用外壳）；其余页面克制，不铺流动底。**不用红、不用紫**（与不要红色、禁紫渐变定版不冲突：流动色域锁冷蓝青区间，变体 hue-rotate ±16° 内）。组件 `FlowGradient.vue`，无 canvas/第三方库。
- **液态玻璃（浩哥参考手机控制中心定版）**：关键面用大圆角（面板 28px/胶囊 999px/圆形按钮）+ 半透明磨砂透出背景色彩 + backdrop blur 18–22px saturate 165% + 1px 亮边 + 内高光/柔和内发光 + 柔阴影。适用：导航、搜索胶囊、轮播文案卡/箭头、认证表单（登录/注册）、试读抽屉、后台侧栏分组、聊天窗、toast 胶囊、圆形图标按钮。守 anti-slop：不玻璃套娃、不满屏卡、文字可读优先，backdrop 不支持回退实底（`@supports`）。
- 后台深度靠表面阶梯+hairline，拒绝投影堆料。

## Shapes

圆角阶梯：标签/徽章 4–6px、按钮与输入框统一 8px、商品卡 12px、轮播大容器 16px、pill 只给筛选 chip/状态/轮播指示。书封圆角 4–6px（书是方物）。禁满屏 rounded-2xl、卡套卡、胶囊泛滥。

## Components

- 商品卡：深色下卡面与画布靠 hairline（border-line）+明度差分清、hover 边框钢蓝灰（brand-text/40），不靠阴影堆料；封面（可试读徽标只出现一次）→ 书名 → 评分（无评价不渲染占位）→ 分类纯文字 → 价格大数字+库存纯文字 → 加购按钮。
- 详情面（2026-12-31 详情轮转纠正）：大封面靠 BookCover 全站 ring-line hairline+一道柔影与蓝黑画布分清（黑底封面不融画布）；右栏同类推荐条目间语义分隔 divide-line/60、封面 64px、书名 14px、价格冷白 15px，右栏与左栏同 sticky；库存状态全页只标一处（评分行 StockBadge：文字+小圆点，有货冷青蓝、缺货/未知冷灰，无红绿），数量行只留可购上限；相关推荐卡与商品卡同 hairline 口径；商品详情正文限宽 max-w-3xl。
- 购物车面（2026-12-31 购物车轮转纠正）：左栏单面板 divide-line/60 分隔条目（不再每条一张卡）、封面 ring-line、页眉带真实本数+继续选书；右栏摘要去套娃（地址不再套描边盒，地址/优惠券/备注/金额靠 hairline 分区）、全页 11px 小字清零（最小 12px、区标题 13px）、备注 2 行、小计冷白 20px tabular、步进器 36px；移动端底部液态玻璃 sticky 提交条（应付合计+提交订单，复用同一 checkout），AI 荐书浮钮在详情/购物车移动端上移避让（bottom-24）。
- 轮播高度上限（2026-12-31 首页轮转纠正）：桌面 clamp(400px,46vh,440px)、移动 512px，商品区 mt-5 紧跟——1440×900 首屏须看到精选商品标题、排序行与第一行商品卡封面主体，移动首屏至少露封面主体，不许 Hero 占满首屏只露卡片顶边。玻璃只留文案卡一层、箭头正圆贴边垂直居中；流动面必须被真实内容填充（浩哥 2026-12-30「太空了」）——简介+库存+价格、右侧书架条叠排真实封面、底部信息带（接口真数统计/分类入口/试读与 AI 入口，纯文字不套卡）、热门搜索词进文案卡；无真实数据整项隐藏，不编造填充。
- **导航语义微动效（浩哥 2026-12-31 定版，借 Muse 左侧栏划过图标会动）**：三层反馈——①容器玻璃圆底淡入+轻微放大（深色蓝黑底冷白/钢蓝微光，无红无霓虹），文字链只底色淡入不整行蹦；②图标按语义各动各的、只动一次不循环：搜索放大镜绕镜片转、购物车轻晃、AI 气泡三点依次跳、铃铛摇、收藏爱心轻脉冲、主题太阳/月亮旋转、书目翻页、秒杀闪电上提、领券票券倾斜、订单上提、运营台网格微转、用户头像点头、菜单横向展开、Logo 双页翻转；③纯图标 tooltip 下方滑入（data-tip，不替代 aria-label）。参数令牌 `.nav-motion`（style.css）：240ms、cubic-bezier(0.34,1.45,0.64,1) 轻弹性过冲、幅度 1–2px/几度、只 transform/opacity/filter 不布局抖动；hover（仅 hover:hover+pointer:fine，触屏不粘滞）与 focus-visible 触发、active 轻缩 0.96；prefers-reduced-motion 全关。后台侧栏复用同套（折叠态 tooltip 出全名）。新导航图标必须挂 nav-motion+语义 nav-ico 类，不许全员同款蹦跳。
- 后台：≥1024px 左侧栏 208px 可折叠 56px，分组商品/交易/内容/系统，选中冷灰蓝浅底胶囊（无左侧墨线，2026-12-31 第二轮去掉压胶囊的 border-l）；订单紧凑行、金额右对齐成列；概览指标带无卡框。移动端横向签。2026-12-31 轮转纠正：液态玻璃尾色/底部内发光令牌化（--liquid-tail/--liquid-bottom-glow），深色收光防侧栏底部洗白压字、浅色现值不变；后台 text-[11px] 清零升 12px（与购物车面同口径）；概览四卡 items-start 自然高度不拉伸留空；次要动作（封面检查/导出 CSV/清除筛选）btn-ghost 降级，冷白主钮只留保存/确认发货等主动作，一处一个主 CTA。第二轮纠正：订单搜索框去 !border-brand 粗描边（全站最后一处）；无权限卡 emoji 锁换内联 SVG；侧栏按钮补 focus-visible 钢蓝 ring、折叠钮移入玻璃容器底部 hairline 分隔不孤悬；近 7 日柱状图零值日 2px 基线刻度不留 void；状态分布待发货条全浓 accent-muted（需处理最醒目）、已发货 /60；订单徽标待发货 bg-accent-soft+accent-muted 字（与 FAQ 启用中同口径，买家订单页共用）；营销中心空状态去描边盒纯文字 py-5；审计表头去 uppercase tracking 与零结果表头同口径。第三轮纠正：.pill 令牌补 focus-visible 钢蓝 ring（概览/订单筛选签共用）、.btn-wine-line 边框 hairline；概览库存提醒按钮/热销书名链/订单号链/图书与 FAQ 编辑删除文字链/FAQ 启停开关/营销返回链与 Tab 补键盘焦点环；库存预警缺货徽标与 FAQ 停用开关去 camel 旧令牌改 mist 实底（后台 camel 清零）；库存两处空态去描边盒纯文字左对齐、✅ emoji 换内联 SVG 对勾，营销加载错误去描边盒；状态分布/柱状图/热销营收/库存大数字/订单总数/营销计数 tabular-nums；零结果与审计表头、订单行、知识库统计卡、图表基线 border-line/60 hairline。第四轮纠正（2027-01-01 10:17）：三处 checkbox（低库存筛选/订单批量选择/FAQ 启用）accent-primary 深色近黑不可见改 accent-accent-muted 并补 focus-visible 钢蓝 ring，全站 accent-primary 清零（与购物车 radio 同口径）；AdminView 残留 border-line 全强度统一 /60 hairline（含 file 按钮、导入拖放静息态、封面检查/导入结果/分类合并/知识库测试盒与分隔线，拖放高亮 border-ink 与提示条左线保留）；封面检查与导入报告计数 tabular-nums。第五轮纠正（2027-01-01 16:17）：侧栏 Tab aria-current 标当前面、aria-label 全名（折叠一字态读屏报全名、库存预警带低库存本数）、折叠钮 aria-expanded；走势指标切换与订单/FAQ 筛选胶囊 aria-pressed；状态分布条与柱体 aria-hidden、柱状图每天 sr-only 明细（日期/单数/营收）；订单共 N 笔与批量发货结果 aria-live、确认发货 aria-label 带订单号；FAQ 启停 role=switch+aria-checked、编辑/删除 aria-label 带问题，图书编辑/删除带《书名》；审计表 th scope=col+sr-only caption、加载 aria-busy；营销中心 Tab aria-current、关停秒杀 aria-label 带活动标题、骨架 aria-busy。第六轮纠正（2027-01-01 22:17）：图书/分类新增/FAQ/试读章节四表单 16 处 label 补 for/id 关联（此前无 for 点标签不聚焦、读屏读不到字段名，营销中心表单本已关联）；书名/作者 maxlength=100、分类名称 100/描述 255 与库列对齐（编辑态已有、新增态补齐），图书简介与 FAQ 回答标签补字数计数与试读章节同口径；四表单必填 aria-required、库存与 FAQ 关键词说明 id 化 aria-describedby、当前封面说明关联封面文件输入（无封面不留悬空引用）；价格 inputmode=decimal、排序值/章序 inputmode=numeric，数字字段 tabular-nums。第七轮纠正（2027-01-02 04:17）：图书列表筛选分类 select 与图书表单分类 select 共用 id=admin-book-category 致点筛选标签聚焦表单，筛选改 admin-book-filter-category；后台 bg-primary 近黑残留清零（状态分布已完成段/柱状图 hover/导入报告徽标/FAQ 筛选选中/FAQ 启停开关轨道改 brand/on-brand 令牌对，开关旋钮启用 on-brand、停用 surface）；删书/删 FAQ/FAQ 启停/单笔确认发货加 pending 标记禁用+aria-busy 防连点（发货与批量发货互斥）；后台与营销中心表单字段补 name 属性；库存/订单/FAQ/试读图书/审计五搜索 form 补 role=search+aria-label。第八轮纠正（2027-01-02 10:17）：后台写操作在飞冻结整表（与登录注册第八轮同口径）——图书保存与 FAQ 保存此前共用同一 saving 标记（存图书时 FAQ 钮也报「保存中…」、并发时先完成者 finally 误清后者标记），拆 bookSaving/faqSaving 各自入口守卫；图书/FAQ/秒杀/优惠券四表单 fieldset :disabled 冻结+form aria-busy（此前保存中可改输入、成功 reset 把在飞改动整份清掉）；封面上传补 uploadingCover pending（此前无状态：可重复选文件、可在上传完成前保存图书把空封面存进去，上传中文件输入与保存钮禁用并明示「封面上传中…」）；一键补货补入口守卫且处理中全行补货钮与数量输入禁用、本行 aria-busy（此前只禁本行可并发补多本）；关停秒杀处理中全行禁用（此前其余行可点但被入口守卫静默吞掉）；.input-field:disabled 令牌层弱化但可读（与 .auth-input:disabled 同口径）。第九轮纠正（2027-01-02 16:17）：后台列表加载失败不伪装空态（与购物车第九轮同口径）——图书/订单/FAQ/库存预警/审计五张分页列表此前失败只弹 toast（图书初次失败显「书库暂无图书」、审计显「还没有后台操作记录」、FAQ 永久显「正在加载…」、订单/库存留空白），现各记常驻 loadError：无数据失败显「X 加载失败」+重新加载 role=alert，有旧数据刷新失败保留旧列表并上方明示上次内容+重试，空态只在成功加载（loadedOnce）后出现，列表加载不再弹 toast 避免初次 loadAll 多 toast 叠加；分类抽 loadCategories 独立加载+序号+常驻错误，分类页不报「共 0 个分类」、导入提示不报「还没有现有分类」伪装真空；数据概览 loadOverview 补请求序号防手动刷新与 loadAll 并发旧响应覆盖；营销中心 loadedOnce 后刷新（创建/关停后）保留已有内容，骨架/整页错误只留首次加载，刷新失败上方常驻提示+重试并补请求序号。第十轮纠正（2027-01-02 21:17）：后台四表单（图书/分类新增与编辑/FAQ/试读章节）校验不再只弹 toast——表单 novalidate 后前端统一校验（空白 trim 判定、价格 >0、分类必选、库存非负整数或留空），错误落字段下方钢蓝灰玻璃胶囊 .field-error（与 .auth-error 同令牌、不用红）role=alert，aria-invalid+aria-describedby 关联、.input-field[aria-invalid] 钢蓝左边线，提交聚焦第一个错误字段、真实输入只清本字段、重置/切换编辑对象清全部；服务端错误按文案关键词归属回字段（如「该分类已存在」贴分类名称），无法归属才 toast 不双报；分类新增补 categoryCreating pending 守卫+fieldset 冻结（此前连点可重复提交）、名称描述 trim 后提交；低库存补货数量非法贴行内错误并聚焦该行输入。
- 个人中心面（2026-12-31 个人中心轮转纠正）：Account/Orders/Favorites/Addresses/Coupons/Notifications/OrderDetail 全组 text-[11px] 清零升 12px；到货提醒/我的评价列表去 border 盒套娃只留 divide-line/60（与购物车单面板同口径），空状态去 dashed 边框盒并收高（py-5 不留大 void）；组内搜索框去掉 !border-brand 粗描边回归 input-field 口径；成功/错误提示去 border 描边只留底色。（第二轮 2026-12-31 23:17：Coupons 四处空/错误状态去描边大盒改纯文字左对齐、主 Tab/筛选补 focus-visible 钢蓝 ring；OrderDetail 已取消横幅与 Notifications 下单图标去 camel 旧令牌名改 accent 钢蓝灰、已取消图标徽标改 mist 实底；Addresses 表单错误落钢蓝灰玻璃胶囊 role=alert、删除确认去描边只留淡底。）（第三轮 2027-01-01 05:17：BuyAgainResultCard 残留 11px 清零、警告盒去 camel 改 accent 淡底、divide-line/60，个人中心组 camel 全清；Account/Orders/Favorites/Addresses/Notifications/OrderDetail/Coupons 文字链与卡片按钮、Addresses 默认开关、FavoriteButton 补 focus-visible 钢蓝 ring；计数/金额/日期/电话全组 tabular-nums；Addresses 加载错误去 card-surface 大盒改纯文字左对齐、OrderDetail 操作错误去描边 role=alert；残留 border-line 全强度与 /70 统一 /60 hairline（含 Coupons 票券虚线分隔）；Account 到货状态徽标补 rounded-full 内边距、OrderDetail 未达步骤序号底 bg-line 改 mist 实底。）（第四轮 2027-01-01 11:17：bg-primary 深色近黑（#05080E）不得用作开关轨/小钮/徽标底——Addresses 默认开关改开 bg-brand+钮 bg-on-brand、关 bg-mist+钮 bg-accent-muted 并 role=switch/aria-checked（旋钮须 left-1 锚定、关 translate-x-0/开 translate-x-5，无 left 靠静态居中会溢出轨右缘），确认删除改 btn-primary 小号，Notifications 已完成徽标与 OrderDetail 已到达步骤序号改 bg-brand text-on-brand 令牌对；Account/Addresses 表单补 autocomplete/inputmode/aria-required/enterkeyhint（地址表单不加 required 保留自定义校验文案），当前密码 maxlength=100 对齐后端，成功 role=status/错误 role=alert，到货提醒与我的评价空态左对齐；组内搜索框统一 maxlength=100+enterkeyhint=search+autocomplete=off。）
- 首页第二轮（2026-12-31 首页轮转纠正）：HomeView/HotSearchKeywords/CatalogToolbar text-[11px] 清零升 12px（榜单作者/评分、分类精选共 X 本、热搜计数、价格区间已筛选标签）；首页两处搜索框（Hero fallback/筛选视图）去掉 !border-brand 回归 input-field；高评分榜条目加 border-t border-line/60 hairline 台账线（不套卡）、价格升 16px 冷白大数字；分类精选封面栅格按实际本数分列（≥3 本三列、2 本两列填满），不留空位像缺图。
- 首页第三轮（2027-01-01 首页轮转纠正）：BookCard 卡面 border-line/60 hairline、hover 钢蓝灰 accent-muted/50（F3 蓝黑网格不全描边），封面/书名链接补 focus-visible 钢蓝 ring；PaginationBar 非当前页去描边盒改 mist/40 实底、当前页去 border、页码 tabular-nums+焦点环；热搜词/排序切换/榜单与分类精选「查看全部」文字按钮、榜单行与分类精选封面链接补 focus-visible ring；SkeletonCard 内边距对齐 BookCard p-3.5、按钮骨架 h-9 减跳版；服务说明区顶线 border-line/60 与全站 hairline 同口径。
- 首页第四轮（2027-01-01 06:17 首页轮转纠正）：Hero 信息带统计标签与分类计数 11px 升 12px（首页小字下限 12px 全面清零含 scoped CSS），hero-cat/hero-hot-word/hero-entry 补 focus-visible 白色 outline（流动深底上钢蓝 ring 不可见时用冷白），Hero 价格/评价数/分类本数 tabular-nums；BookCover 占位眉题 11px 升 12px、封面 ring-line 改 ring-line/60 hairline；AppNav 6 处 11px 清零（搜索命中标签/购物车与未读角标/用户菜单头，角标 tabular-nums）、border-line 全强度 5 处统一 /60、用户菜单链接与搜索建议钮补 ring-inset 焦点环、移动建议价格 tabular-nums；HomeView 共 X 件/共 X 本、CatalogToolbar 已筛选标签与价格输入、PaginationBar 摘要、BookCard 评价数 tabular-nums，工具栏分隔 bg-line/70 改 /60；CategoryPills 补 aria-pressed 与排序胶囊同口径。
- 首页第五轮（2027-01-01 12:17 首页轮转纠正）：bg-primary 深色近黑不得用作小面积选中/身份底（与个人中心第四轮同口径）——AppNav 用户头像与 PaginationBar 当前页码改 bg-brand text-on-brand 令牌对（当前页 font-semibold，页脚/封面占位整面深底不在此列）；HeroCarousel 移动端评分行 11px 残留升 12px（scoped CSS 须 grep font-size: 11px 不能只查 text-[11px]）、背景图与 AppNav 联想封面 decoding=async；首页四处搜索框（HomeView fallback/筛选、AppNav 桌面/移动）统一 maxlength=100+enterkeyhint=search+autocomplete=off+aria-label，移动菜单钮 aria-expanded/aria-controls；CatalogToolbar 价格区间输入回车直接应用（不在 form 内此前回车无反应）+enterkeyhint=done、工具栏钮 type=button；BookCard 加购钮与 FavoriteButton（新增可选 bookName prop）aria-label 带《书名》，整页同名按钮读屏可区分；翻页滚动改到 #catalog 不再固定 320px、商品区 aria-busy、共 X 件 aria-live=polite。
- 首页第六轮（2027-01-01 18:17 首页轮转纠正）：商品区/高评分榜/热门书单/分类精选 section aria-labelledby 关联各自标题（catalog/rank/hot/topics-heading）；按评分排序切换钮 aria-pressed；书目加载骨架 sr-only role=status+骨架 aria-hidden；热门书单横滑区 role=region+tabindex=0 键盘可滚、焦点环；榜单行 aria-label 带名次《书名》作者价格、分类精选封面链 aria-label 带《书名》；翻页/跳分类/热搜滚动尊重 prefers-reduced-motion 改 auto（与详情 Tab 同口径）；CatalogToolbar 排序组与价格区间组 role=group 命名、应用/清除 aria-label 带价格区间、已筛选标签 aria-live；HotSearchKeywords 组命名+按钮 aria-label 搜索「词」；PaginationBar 改 nav 语义、摘要 aria-live、上一页/下一页 aria-label 带目标页；BookCard 封面链 aria-label 带《书名》、评分行 role=img 汇总朗读；CategoryPills 组命名+按钮 type=button。
- 首页第七轮（2027-01-02 00:17 首页轮转纠正）：全站四处搜索（AppNav 桌面/移动、HomeView Hero fallback/筛选视图）输入补 name=q、四 form 补 role=search+aria-label 命名（与个人中心搜索 form 同口径）；AppNav 桌面/移动与 HomeView fallback 三处只有 aria-label 无 label 的搜索补 sr-only label for/id（desktop/mobile/home-search-input）与筛选视图同口径；AppNav 联想 combobox 补 aria-activedescendant 条件关联当前高亮 option（desktop/mobile-suggest-option-{index}，无高亮不留悬空引用），键盘上下移动读屏可知当前项；CatalogToolbar 价格区间两输入补 sr-only label for/id（price-min/max-input）+name=minPrice/maxPrice 与 payload 同名；搜索零结果兜底 section aria-label 改 aria-labelledby 关联 zero-result-heading 与首页其余 section 同口径。
- 首页第八轮（2027-01-02 06:17 首页轮转纠正）：异步写操作 pending 互斥下沉 store——书卡加购此前无守卫（连点重复加、并发完整购物车响应乱序徽标回退），cart store 补 addingBookId 单标记入口守卫，处理中全部加购钮禁用、本书 aria-busy+「加入中…」（同书在商品流/热门书单/零结果推荐多卡同步，分类/收藏/购物车推荐卡同受益）；收藏心形此前各卡本地 busy 互不知情（同书两处并发 toggle 互相抵消），favorites store 补 togglingBookId 互斥，FavoriteButton 改读 store 标记全心形禁用、本书 aria-busy；HomeView load() 补请求序号，快速切换筛选/翻页时旧响应后到不再覆盖新结果（toast 与 loading 收尾同理只认最新一次）。
- 首页第九轮（2027-01-02 12:17 首页轮转纠正）：页码与排序筛选同口径入 URL（page=1 省略、非法回落 1、changePage 走 push 后退可回上一页、筛选变更不带 page 自然回第 1 页；URL 页码越界 replace 钳制到末页/结果为 0 去 page，不把页码不存在误报成无商品）；PaginationBar 当前页按钮禁用（点当前页不再重复加载+滚动，全站分页受益）；HeroCarousel 补 visibilitychange（隐藏清定时器、恢复可见重新计满 5 秒，切后台回来不立刻翻页）、touchcancel 单独收尾不误判滑动翻页、schedule 暂停态不排定时器靠 isPaused watch 恢复重排；AppNav 退出登录补 loggingOut 守卫（桌面/移动禁用 aria-busy「退出中…」，连点不发两次 logout/两次 toast）；导航搜索词与 URL q 同步（只在 q 本身变化时同步、程序化赋值不触发联想弹出，排序等 q 不变的 query 变化不打扰未提交草稿，返回完整首页/分类/后退不再留旧词）；移动端 Hero 卡内热词行隐藏、分类入口单行横滑、slide 底部预留 148px（热词行曾把文案卡顶高、书封压进底部信息带与统计数字重叠，截图抓到）。
- 首页第十轮（2027-01-02 17:17 首页轮转纠正）：书目加载失败不伪装空态（与购物车/后台/个人中心第九轮同口径）——此前 load() 失败只弹 toast，首载失败 result 为 null 落 EmptyState「没有找到符合条件的商品」伪装无商品无重试，筛选/翻页刷新失败旧网格冒充新结果。现记常驻 loadError：首载失败显「书目加载失败」+重新加载，刷新失败保留旧网格并上方明示上次内容+重试，成功清除，书目加载不再弹 toast；分类与书目请求解耦（allSettled，分类失败保留旧分类不连带丢弃已成功书目）；商品区骨架只留尚无数据的首载，已有网格刷新保留旧内容不整表替换跳版。
- 详情第二轮（2026-12-31 详情轮转纠正）：BookDetailView/ReviewSection/PreviewDrawer text-[11px] 清零升 12px；移动端购买栏改液态玻璃浮条（bottom-3 左右 12px、rounded-2xl，与购物车 sticky 条同口径，不再实底贴边条），页面 pb-28 避让固定栏末尾内容不被遮；相关推荐去 border/bg-surface 套盒（封面 hairline、书名 14px、价格 15px 冷白）；规格/试读章节分隔统一 divide/border-line/60，章节 hover 用 surface/70 浅一层（深色下不用 canvas 发暗）。
- 详情第三轮（2027-01-01 详情轮转纠正）：按钮令牌 .btn-primary/.btn-preview/.btn-preview-solid/.btn-ghost/.btn-wine-line 统一补 focus-visible 钢蓝 ring（令牌层一处改、全站受益，不逐页散补），btn-ghost 边框 hairline border-line/60；详情面包屑/分类链/画廊缩略图/试读预览卡/数量步进器（ring-inset）/同类与相关推荐链接/吸顶 Tab（ring-inset）/试读章节行（ring-inset）补键盘焦点环；Tab 栏底线与步进器边框 border-line/60；加载骨架与真实三栏对齐（gap-7、去 card-surface 套盒、右栏封面骨架 64px 与真实同宽）减跳版；试读错误/空状态与评价错误/空状态去 bg-canvas/card-surface 大盒改纯文字左对齐 py-6，评价加载骨架去卡；星级筛选胶囊 border-line/60+焦点环、计数与规格值 tabular-nums；试读抽屉关闭钮/章节钮补焦点环，演示横幅/目录栏/正文分隔/页脚边框统一 border-line/60。
- 详情第四轮（2027-01-01 07:17 详情轮转纠正）：封面缩略图未选态 border-line 全强度改 /60（详情组最后一处）、试读预览卡 border-2 改 border preview-teal/40；Tab 评价数/库存上限/试读总字数与上限/章节字数 tabular-nums；同类推荐与相关推荐空状态去居中改左对齐纯文字；评价标题 text-xl 改 text-base font-bold 与商品详情/规格参数区标题同口径，评价列表逐张 card-surface 套盒改 divide-line/60 台账线（写评价表单卡保留），共 X 条/字数计数/评价日期 tabular-nums，评价空状态 py-6 收 py-5；到货提醒钮补 focus-visible 钢蓝 ring、未订阅 border-brand 改 /60；试读抽屉进度已读/上限、目录共 X 章、全章字数 tabular-nums。
- 详情第五轮（2027-01-01 13:17 详情轮转纠正）：面包屑改 nav aria-label=面包屑、分隔符 aria-hidden、补当前书名 truncate+aria-current=page（长书名不撑破）；画廊缩略图 aria-pressed、试读预览卡 aria-label 带《书名》；数量步进器 role=group+增减钮 type=button、数量 aria-live=polite（与购物车第四轮同口径）；加购/立即购买（桌面+移动浮条）aria-label 带《书名》、FavoriteButton 传 book-name、StockAlertButton 新增可选 bookName 使到货提醒 aria-label 带书名；吸顶 Tab aria-current、scrollToTab 尊重 prefers-reduced-motion 改 auto 滚动；评价 textarea aria-describedby 字数计数、我的评分状态 aria-live；试读抽屉 dialog aria-label 带书名、章节钮 aria-current、进度条 aria-label；BookCover 封面图 decoding=async 全站受益。
- 详情第六轮（2027-01-01 19:17 详情轮转纠正）：详情/同类推荐/试读/相关推荐/评价加载骨架统一 aria-busy+sr-only role=status、骨架 aria-hidden（与首页/购物车同口径）；商品详情/目录与试读/规格参数/相关推荐 section aria-labelledby 关联各自标题 id、同类推荐 aside aria-labelledby、吸顶 Tab 栏改 nav aria-label=详情页导航；同类推荐行 aria-label 带《书名》作者价格、相关推荐封面链带《书名》；数量上限提示 id 与步进器 aria-describedby 关联；试读钮（桌面+移动浮条+打开抽屉）/「更多」/各重试钮 aria-label 说明对象带书名；目录章节钮 aria-label 带章号标题与试读/购买后解锁状态；ReviewSection 新增可选 bookName 使评价输入/发表修改/删除带《书名》、头像首字母 aria-hidden 不与用户名重复朗读、共 X 条 aria-live；试读抽屉关闭钮带书名、目录 aside 与正文区 tabindex=0 键盘可滚并命名、目录章节钮带状态、限购卡与底部购买条加购/立即购买带《书名》。
- 详情第七轮（2027-01-02 01:17 详情轮转纠正）：评价写框补 sr-only label for/id（review-content-input）+name=content+aria-required，写评价区改 form aria-labelledby 关联标题、发表钮 type=submit+aria-busy、删除钮 aria-busy、评价日期改 time 带 datetime；StarRating 可点选星 aria-pressed 改仅当前星（此前 n<=value 多颗同报 pressed）+星钮 focus-visible 钢蓝 ring，只读星补 role=img 使 aria-label 生效、星数一位小数；试读抽屉打开焦点移入关闭钮、关闭还原打开前焦点，dialog 改 aria-labelledby 关联书名标题，切章滚动尊重 prefers-reduced-motion（此前 smooth 写死），「继续读下一章」aria-label 带下一章号标题、购买钮 aria-busy 随 buying；画廊两缩略图 aria-label 带《书名》，数量 aria-live 改 sr-only「当前数量 X 本」+数字 aria-hidden（span aria-label 无 role 被忽略），移动购买浮条 role=region aria-label=购买操作；FavoriteButton 处理中 disabled+aria-busy（此前只靠 click 守卫）、StockAlertButton aria-busy。
- 详情第八轮（2027-01-02 07:17 详情轮转纠正）：cart store add() 返回 boolean（被 addingBookId 互斥拦下或接口失败为 false），详情与试读抽屉「立即购买」仅加购成功才跳购物车（此前失败/被拦也跳，用户以为买到了；抽屉失败不关）；详情桌面+移动浮条加购/立即购买接 addingBookId pending（处理中全禁、本书 aria-busy+「加入中…」+aria-label 正在加入，与 BookCard 同口径），数量步进器处理中禁用防改量与在飞请求不一致；试读抽屉 buying 改读 store 标记不再本地双轨，aria-busy 只标本书、加购钮处理中文案「加入中…」。
- 详情第九轮（2027-01-02 13:17 详情轮转纠正）：分区 Tab 入 URL hash（scrollToTab 用 history.replaceState 写 #section-* 不走 router，避免 scrollBehavior 回顶部与平滑滚动打架、不污染后退栈；图书渲染后 hash 命中五分区才落位，深链 #section-reviews 不再落页首；每本书只首次渲染落 hash，到货提醒 409 刷新不拽回旧分区；跳另一本书清旧 hash、Tab 回商品详情；移动端 Tab 栏只调自身 scrollLeft 把高亮分区滚进可见区不用 scrollIntoView 抢整页滚动，深链落位 700ms 后二次对齐防试读区异步展开顶偏）；IntersectionObserver scrollspy 使手动滚动时 Tab 高亮随所见分区（rootMargin -25%/-65%、程序化滚动 900ms 内抑制途经中间分区误报）；ReviewSection load() 补请求序号（发表/删除刷新、登录态变化、翻页切筛选并发只认最新，loading/refreshing 同理），发表/修改/删除成功回全部筛选第 1 页（停在不匹配星级筛选下刚发的评价看不见像没发成功），提交钮去 @click 双触发只留 form submit；PreviewDrawer 补焦点圈闭（aria-modal 下 Tab/Shift+Tab 只在抽屉内循环、焦点在外拉回首/末，不穿出落到遮罩后控件，与第七轮移入/还原配套）；详情主数据加载失败 EmptyState 补「重新加载」走 loadPage（与同类/试读/评价重试同口径，此前只能整页刷新）。
- 购物车第二轮（2026-12-31 购物车轮转纠正）：移动端条目书名 line-clamp-2 全显不省略、小计移到步进器行右侧（桌面小计列保留，<640px 隐藏右列）；左栏条目面板下方「顺手再看看」用真实高分书（ratingDesc、过滤已在购物车、取 4 本 BookCard、失败整区隐藏）填充桌面 void，不编造销量促销；面板边框统一 border-line/60、应付合计 tabular-nums、步进器 hover 浅底、移除触控区加大；无地址/底部说明收紧一句；移动端 pb-24 避让 sticky 提交条。
- 详情第十轮（2027-01-02 18:17 详情轮转纠正）：详情加载失败不伪装不存在（与首页第十轮/个人中心第九轮同口径）——此前 load() 失败一律显「没有找到这本书」，500/断网误报不存在；现 404（后端「这本书不存在或已下架」）才显没有找到，其余显「图书加载失败」+原因+重新加载。同书刷新（到货提醒 409 emit refresh）不再整页骨架替换、数量不重置（刷新后库存变小钳制数量），刷新失败保留旧详情并上方常驻明示上次内容+重试，首载/跳另一本书才骨架不显旧书。PreviewDrawer 接收 previewError 并 emit retry：试读接口失败时开抽屉显「试读内容加载失败」+重新加载，与目录区同口径，不误报「暂未开放试读」。
- 购物车第三轮（2027-01-01 购物车轮转纠正）：警告条去 camel 旧令牌名改 bg-accent-muted/10 钢蓝灰淡底；步进器边框 border-line/60、增减钮 focus-visible ring-inset、移除钮/书名链/继续选书/全部书目/管理地址/去领券等文字链补 focus-visible 钢蓝 ring；地址单选 label focus-within ring（键盘选地址焦点可见）；地址/优惠券错误落钢蓝灰玻璃胶囊 role=alert（不用红，与地址表单同口径）；加载骨架对齐真实左栏单面板 divide 行+右栏摘要（封面/步进/小计骨架同位）减跳版，不再三块大盒；应付合计顶线 border-line/60、图书数量与单价 tabular-nums；.input-field 边框令牌层统一 border-line/60 hairline 全站受益。第四轮纠正（2027-01-01 08:17）：地址单选 radio accent-primary 深色下近黑不可见改 accent-accent-muted 并放大 16px（后台三处 accent-primary 残留待后台第四轮同改）；条目封面 ring-line 改 /60 hairline；页眉本数/地址电话/已选优惠金额/超库存本数 tabular-nums；步进器 role=group+数量 aria-live；警告条升 13px；移动 sticky 条补本数。第五轮纠正（2027-01-01 14:17）：条目封面改可点进详情（aria-label 带《书名》、封面图 alt 置空不与书名链重复朗读、decoding=async）；步进器 group/增减钮/移除钮 aria-label 带《书名》多本可区分，数量 1 时减少钮说明减到 0 将移除；警告条 role=status、超库存提示 aria-describedby 关联步进器；加载骨架 aria-busy+sr-only role=status；地址单选组 role=radiogroup、地址/券加载 aria-live；券 select 与备注 textarea aria-describedby 各自提示/字数；移动端只留 sticky 一个提交钮（摘要按钮 lg 以上显示）、提交钮 aria-label 带应付金额、应付合计 aria-live；「顺手再看看」aria-labelledby。第六轮纠正（2027-01-01 20:17）：条目面板改 section aria-label=购物车图书、条目改 ul/li 列表语义（警告条在列表外、divide 分隔不变）；订单摘要 aside aria-labelledby 关联标题、收货地址标题 h3 id 化且 radiogroup aria-labelledby 关联、地址 radio aria-label 带收货人电话完整地址与默认标记、地址/优惠券区块 aria-busy 随加载态；优惠券/订单备注 label id 化且区块 aria-labelledby 关联、备注字数 aria-live 并写明「已输入 X/200 字」；摘要金额行改 dl/dt/dd 语义；未登录时摘要补「登录后可选择收货地址与优惠券再提交」、桌面与移动提交钮 aria-label 带「需先登录」、提交中 aria-busy；移动 sticky 条 role=region aria-label=结算操作、应付 aria-live+atomic 与桌面同口径。第七轮纠正（2027-01-02 02:17）：步进/移除加 pendingBookId 处理中禁用+aria-busy（store 无守卫，连点 + 并发以同一 quantity 计算会丢一次增量）；数量 aria-live 改 sr-only「《书名》当前数量 X 本」+数字 aria-hidden（与详情第七轮同口径，此前只报数字不知哪本）；提交失败除 toast 外摘要区常驻 checkoutError role=alert 钢蓝灰玻璃胶囊、桌面与移动提交钮 aria-describedby 条件关联、重试开始清除；备注 textarea name=buyerRemark、优惠券 select name=couponId 补齐（与个人中心/首页补 name 同口径）；备注字数去 aria-live（每敲一字播报太吵，aria-describedby 保留）；+ 钮达库存上限 disabled 时 aria-label 说明已达上限本数。第八轮纠正（2027-01-02 08:17）：提交订单前状态必须落定——改量/移除（pendingBookId）或推荐区加购（addingBookId）在飞、登录后地址/优惠券加载中时，桌面与移动提交钮禁用并在摘要区 role=status 明示原因、aria-describedby 关联，checkout() 入口同守卫（此前在飞可提交、订单按服务端购物车生成与所见不一致，地址/券加载中提交会丢默认地址与最优券全价下单）；提交中冻结结算输入（地址 radio/优惠券 select/备注/步进/移除禁用），cart store 补 checkoutInProgress 标记使全部加购入口提交中禁用、add() 入口守卫（防加购与下单清车竞态把刚加的书清掉）；条目移除或数量减到 0 后焦点落回购物车标题（tabindex=-1），不随行卸载掉回 body。第九轮纠正（2027-01-02 14:17）：购物车加载失败不再伪装空购物车——cart store refresh 记 loadError 并补请求序号（并发刷新只认最新、失败保留旧数据），无数据加载失败显示「购物车加载失败」+重新加载（区别于真空），有旧数据刷新失败时条目上方明示上次内容+重试；已有数据时 refresh 不再整页骨架闪烁（骨架只在尚无数据时）；地址/优惠券加载失败错误胶囊内补「重新加载」重试、两加载补请求序号（此前失败只能无地址/无券下单）；某条目改量/移除在飞时全部条目步进/移除禁用（此前其余行看似可用、点击被守卫静默吞掉，aria-busy 仍只标处理行）；提交失败常驻错误在改数量/换地址/换券后清除不留过期原因；手动选的优惠券因金额跌破门槛被清除时明示「本单未达使用门槛，已取消使用」role=status，不再静默清除让应付跳变无解释。第十轮纠正（2027-01-02 19:17）：结算不静默降级——条目数量超过当前库存（含库存 0、未知不算）时桌面与移动提交钮禁用并明示原因、checkout 入口同守卫（此前警告条说请调整数量、提交钮仍可点、服务端必拒）；地址/优惠券重新加载失败保留上次列表与已选、错误胶囊明示上次内容（此前失败清空丢已选、应付跳回全价），重试成功已选仍在列表中不重置回默认/最优；地址/券加载失败且无上次内容、或购物车刷新失败时提交钮禁用并明示原因（避免静默改用注册地址/不用券全价/按过期购物车下单），重新加载成功自动解除。
- 表单标签永远可见，错误贴字段；触控 ≥44px；focus ring 不删；假表单零容忍。
- 个人中心第五轮（2027-01-01 17:17 个人中心轮转纠正）：订单状态筛选胶囊与券包筛选 aria-pressed、领券中心/我的券包 Tab aria-current；共 N 笔/本/条与未读数 aria-live=polite；再次购买/查看详情/打印清单/取消订单/确认收货 aria-label 带订单号，领券/去使用带券名，地址编辑/设默认/删除/确认删除带收货人，通知整卡 aria-label 标未读/已读+标题、全部已读带未读数；各页加载骨架 aria-busy+sr-only role=status；订单进度当前步 aria-current=step；账号资料/修改密码 form aria-labelledby 关联标题。
- 个人中心第六轮（2027-01-01 23:17 个人中心轮转纠正）：全组 21 个输入补 name 属性配合 autocomplete/密码管理器（账号资料/改密/地址表单字段名与 payload 同名、6 处搜索框 name=q，与登录注册第六轮同口径；组内 label 此前本已 for/id 关联不重复施工）；地址/通知搜索补 sr-only label for/id（此前只有 aria-label），全组 6 个搜索 form role=search+aria-label 命名；长字段标签字数计数：账号收货地址（x/255）、详细地址（x/200）、地址标签（x/20）；用户名不可修改说明/新密码至少 6 位提示/默认地址开关说明 id 化 aria-describedby 关联对应控件，地址表单 aria-labelledby 关联标题；资料/改密/地址三表单成功与错误提示 id 化、提交钮 aria-describedby 条件关联（无提示不留悬空引用）+提交中 aria-busy。
- 个人中心第七轮（2027-01-02 05:17 个人中心轮转纠正）：异步写操作 pending 必须互斥而非只禁本行——Favorites 取消收藏此前无守卫补 cancelingBookId（入口守卫+全行禁用+aria-busy+取消中…）；Addresses 设默认/确认删除补入口守卫且处理中全组编辑/删除/设默认禁用（此前可并发点另一条、workingId 被覆盖且先完成者 finally 误清后者标记），确认删除/设默认处理中文案；Coupons claimDisabled 改 claimingId!==null 全券互斥（同理防标记覆盖）；Account 保存资料/改密补入口守卫（回车重复提交不并发），到货提醒取消/评价删除补 aria-busy 且处理中同组全禁。
- 个人中心第八轮（2027-01-02 11:17 个人中心轮转纠正）：写操作在飞冻结整表（与登录注册/后台第八轮同口径）——Account 账号资料/修改密码两表单 fieldset :disabled+form aria-busy（此前保存中可改输入，资料成功被服务端响应整份回填、改密成功整表清空，在飞改动被无声吞掉）；Addresses 地址表单同冻结，取消/收起表单保存中禁用，列表编辑/设默认/删除/确认删除 saving 时一并禁用，openCreate/openEdit/closeForm/makeDefault/confirmDelete/save 入口守卫补 saving/workingId 互斥（此前保存中可切编辑另一条，成功 closeForm 把新表单关掉丢改动；保存成功收起表单须绕过 closeForm 守卫直接置 showForm=false，因 saving 在 finally 前仍为 true）；Notifications 全部已读与单条打开互斥（markingAll 中全行禁用、opening 中全部已读禁用，此前其余行可点被守卫静默吞掉、markAll 落定 load 与单条跳转竞态）。
- 个人中心第九轮（2027-01-02 16:17 班续个人中心轮转纠正，与购物车/后台第九轮同口径）：列表加载失败不伪装空态、刷新失败常驻明示带重试——Orders/Favorites/Notifications/Addresses 首载失败本已有错误态，但 loadedOnce 后刷新失败只弹 toast、旧列表冒充最新，现各记常驻 loadError、刷新失败保留旧列表并上方明示「X 刷新失败（原因），以下为上次加载的内容」+重新加载、成功清除、列表加载不再弹 toast，Addresses/Notifications 骨架只留首载；Coupons 领券中心与我的券包各补 loadedOnce+loadError+请求序号（此前中心每次刷新整页骨架/失败藏旧券、券包首载失败显「券包还是空的」伪装空券包、两加载无序号），骨架/整页错误只留首载；OrderDetail 区分失败性质（403/404 才显「订单不存在或不属于你」，500/断网显「订单加载失败」+重新加载，此前一律误报不存在且无重试），load/refreshQuietly 共用请求序号；Account 资料加载失败单独记 loadProfileError 上方常驻提示+重新加载，未成功加载前资料 fieldset 冻结不可保存（此前空字段表单可编辑、错误与保存错误同字段混杂）。
- **认证面（登录/注册，2026-12-30 定版）**：分屏左品牌故事（真实功能点+真实书封小条填充，无数据整条隐藏）右表单列，深色默认下表单列为深蓝黑玻璃面与蓝黑沉浸衔接（不再突兀白卡），浅色模式仍为白卡；输入 48px 实底微透、持久标签在字段上方（placeholder 只作示例）、focus 钢蓝 2px ring+标签变色；错误贴字段（aria-describedby/aria-invalid，不用红：深灰字+钢蓝左边线）、提交后聚焦首错、登录失败保留用户名只清密码；密码显隐切换；主按钮黑胶囊、空表单弱化但可点校验、loading spinner 防重复且不移位；注册分「账号/联系与收货」两组留白分区不套卡；autocomplete 齐全（username/current-password/new-password/tel/email/street-address）；移动单列（品牌区收紧、功能点与书封条桌面才展开）；无自助找回密码不做假链接，明示联系店主。2026-12-31 轮转纠正：左面说明与书封同一流内排布（mt-auto 贴底、封面 124/148px），封面不得压说明文字；分屏 max-w 1180、左面 min-h 500 收 void；空表单弱化按钮对比度必须 ≥4.5:1（深色白 0.58 墨字 6.4:1、浅色墨 0.62 白字约 5.3:1），弱化不等于发灰像禁用；登录页不重复页脚演示说明。2026-12-31 登录注册第二轮纠正：流动 variant 2 色相 -16°→-8°（注册面/轮播第三帧偏绿收回冷蓝青）；字段错误落「深灰玻璃胶囊」（inline-flex 圆角全、深灰半透底+hairline 边、不用红）；密码显隐按钮共用 `.auth-eye`（hover 浅底+focus-visible 钢蓝 ring，键盘焦点可见）；placeholder muted/85 提对比；表单列与艺术面交界 md+ 加 --line/50 hairline；移动单列圆角 24、面板上下 padding 28 收 void；演示账号按钮与注册链同下划线口径。2027-01-01 登录注册第三轮纠正：.auth-input 边框 border-line/60 hairline（与 .input-field 同口径）；提交钮与底部文字链（演示账号/注册/登录）补 focus-visible 钢蓝 ring；显隐钮 hover 改 accent-muted/10（深色 hover:bg-surface 与面板同色不可见）；自动填充 :-webkit-autofill 深浅两态钉回输入底/字色不刷黄底；书封条预留 148px+骨架占位减跳版、无封面整条收起且不留「店内在售书目」误导说明、说明字 white/60→white/75；手机号/联系电话 tabular-nums；.auth-error max-w-full 防长错误溢出。2027-01-01 登录注册第四轮纠正：密码字段大写锁定开启时贴字段提示「大写锁定已开启，密码区分大小写」（keydown/keyup getModifierState、blur 收起、aria-describedby 并入、role=status）；全部必填输入 aria-required=true（novalidate 下读屏仍知必填）；移动键盘 enterkeyhint 中间字段 next、末字段 done；注册密码 maxlength=100 与校验上限对齐、登录用户名 maxlength=40 与库列对齐；艺术面书封 decoding=async。2027-01-01 登录注册第五轮纠正：AuthShell 标题 id=auth-heading，表单列 section 与登录/注册 form aria-labelledby 关联标题；登录密码 maxlength=100 与注册/后端上限对齐、用户名失焦 trim；「填入演示账号」填完焦点落提交钮回车即登录；注册字段失焦即校验（仅非空，未填不提前报错）、手机号失焦先去空格/连字符再校验、其余字段失焦 trim（密码不 trim）；注册密码常驻提示「密码至少 6 位」不只靠 placeholder，aria-describedby 串联提示/错误/大写锁定；注册非字段服务端错误 id=register-error 与提交钮 aria-describedby 关联且出现时焦点移过去（tabindex=-1）。2027-01-01 登录注册第六轮纠正：redirect 在登录↔注册之间贯通不丢（登录页注册链、注册页登录链均带 redirect，注册成功 replace 回 redirect 而非固定首页；仅站内相对路径防外部跳转），带 redirect 时副标题明示回哪（/cart 说清回购物车继续结算、书还在）；登录 2 个/注册 6 个输入补 name 属性配合 autocomplete；AuthShell 副标题 id=auth-subheading，表单列 section 与 form aria-describedby 关联；显隐钮 aria-controls=password；注册手机号 maxlength 11→15 容纳带空格/连字符整串粘贴、输入即清理回 11 位（截断发生在 input 事件前，清理救不回已截断的号）；提交校验失败 sr-only role=status 播报「有 N 处需要修正，已定位到第一处」。2027-01-02 登录注册第七轮纠正：登录失败清密码同时重置密码显隐为隐藏（此前 showPassword 残留 true、下一次输入明文可见），填入演示账号与注册服务端失败同理回到隐藏；校验失败 sr-only 汇总在用户开始修正后即清除不留 DOM 重复播报；AuthShell 移动单列品牌改回首页链接（桌面艺术面 aria-hidden 不设链）；注册收货地址标签补 x/255 字数计数 tabular（与个人中心同口径）；用户名/邮箱补 autocorrect=off，注册用户名 minlength=2、密码 minlength=6 与校验对齐。2027-01-02 登录注册第八轮纠正：认证请求在飞时冻结整张表单——form aria-busy，登录两输入/显隐钮/填入演示账号与注册两 fieldset（六输入+显隐钮）在 loading 时 disabled、fillDemo 入口同守卫（此前提交中可改输入致所见与已发请求不一致、演示账号可整份换掉正在提交的凭据）；登录↔注册互跳链接 loading 时 aria-disabled+tabindex=-1+弱化不可达，且两页 onBeforeRouteLeave 在 loading 时拦下任何离开（外层 click preventDefault 拦不住 RouterLink 内部导航、实测仍跳走，守卫才是真冻结；成功路径 loading 先落定再 replace 不受影响。此前可跳走、成功后被 router.replace 从新页面拽回、失败错误贴已卸载页面无声消失）；.auth-input:disabled/.auth-eye:disabled 令牌层弱化但可读、cursor not-allowed，不吃浏览器默认灰字。2027-01-02 登录注册第九轮纠正：注册页补已登录守卫（watch isAuthenticated immediate 回 redirect/首页，与登录页同口径，此前已登录可打开 /register 再注册新账号并静默切换会话）；redirect 收紧自指与反斜杠（redirect=/login 或 /register 成功后会被送回认证页、/\evil 反斜杠形浏览器按站外解析，两页同口径一律回首页）；服务端错误随修正清除（登录改用户名、注册改任一字段即清 serverError，此前旧错误残留贴密码字段/按钮上方、aria-invalid 误标）。2027-01-02 登录注册第十轮纠正：登录非凭据错误不贴密码字段——只有「用户名或密码不正确」贴密码+清密码，账号锁定/限流/网络/5xx 落按钮上方表单级错误胶囊（聚焦、提交钮 aria-describedby 关联）、保留密码不误标 aria-invalid（此前锁定也清密码贴字段，密码可能本来是对的）；全空格密码两页前端先拦报「请输入密码」贴字段不发请求（后端 @NotBlank 必拒，密码本身不 trim、长度按原文）；注册服务端错误归属扩展到全部字段（联系电话先于手机号判防误贴），无法归属才落按钮上方；注册 serverError/errorSummary 只在真实输入时清除，失焦 trim 等程序化改值不误清；AuthShell 书封坏图 @error 逐张剔除、全部失败整条与「店内在售书目」说明一起隐藏不露破图。

## Do's and Don'ts

Do：真实书封当主视觉；底色交替分区；大胆只花一处（首页轮播），Operate 页克制；功能状态齐全（加载/空/错误/缺货）；动效 ease-out、退出更快、reduced-motion 直达。
Don't：紫色/紫蓝渐变、超大标题、悬浮发光球、玻璃套娃、英文眉题、信任四宫格/服务卡自证、编造促销销量、暖奶油+衬线+陶土文艺脸、emoji 当图标、每段 fade-up。流动渐变是受控例外（见 Elevation 流动纹理渐变条）：只轮播+认证面（登录/注册）两处、冷蓝青不红不紫，扩散到交易/后台页即违规。

## Responsive Behavior

桌面/移动截图双验，重要页多宽度查裁切重叠；移动详情底部固定栏「试读｜加购｜立即购买」；横向滚动只允许类目行/表格容器。

## Iteration Guide

每轮改 UI：Pinterest 先找灵感 → 读本文件 → 改 → 桌面/移动截图 → 独立审查 5 处 AI 痕迹（概念>结构>视觉）→ 修改前后对比 → 纠正点写回本文件。流程封装在 custom skill `anti-slop-design`。

## Known Gaps

生产 MySQL 直连未真跑；真机触摸与 backdrop-filter 回退未实机验证；支付/运费/退换规则待浩哥定版，文案不编造；AI 真实 Key 未配，知识库模式明示。


## 去 AI 味可检查清单（2026-12-30 浩哥「去AI味没落实」全站审计后定版）

每轮改 UI 逐项过，任一命中即改，不许只写规范不落实：

- [ ] **空**：大面（Hero/登录/空状态）有没有被真实内容填充？玻璃卡内文字只占一角、单封面漂在虚空、指示点独占一带 = 不合格。填充只用真实数据（统计真数/真实封面/真实入口），无数据整项隐藏，禁止编造指标凑数。
- [ ] **白卡套白卡**：`card-surface` 无边框（靠表面阶梯）；卡内不再套带框小卡（库存三小卡、价格胶囊框、试读条与按钮重复入口都已删）。一屏同级卡 ≤ 一层。
- [ ] **胶囊泛滥**：`btn-primary` 圆角 8px；胶囊只留 Hero CTA、登录提交、搜索框、圆形图标按钮、状态点。标签/徽标/热门词/快捷问句一律纯文字或下划线链，不做胶囊。grep `rounded-full` 逐处能说清理由。
- [ ] **玻璃套娃**：液态玻璃只在导航、Hero 文案卡、登录表单、聊天窗、试读抽屉；详情购买区/价格/Tab/推荐区/搜索联想下拉不用玻璃。流动渐变只 Hero+登录两处。
- [ ] **英文眉题**：无 eyebrow 工具类、无 tracking 大字距英文小字（页脚 ZHIJIAN BOOKS 已删）、无技术栈炫耀文案（Vue/Spring 字样不进页脚）、后台状态不露英文枚举（PENDING/stock=null 已删）。
- [ ] **按钮墙**：一处主 CTA 一个；次动作描边或文字链；同义入口只留一个（试读入口详情页只留按钮+目录区）。每卡黑按钮墙靠 8px 圆角+价格大数字分层。
- [ ] **分割线乱框**：区块靠留白与底色分区；标题不加竖线装饰条（已全删）；Tab 用下划线不用胶囊容器；表格/目录行分隔线保留（语义需要）。
- [ ] **杂乱小字**：正文最小 12px、辅助最小 11px（`text-[10px]` 全站清零）；口径说明一句话说完，长口径进日志不进界面；同一信息不重复标注（分类行与 Hero 分类入口二选一、热门词只出现一处）。
- [ ] **红绿标签**：全站无红色配色；状态/库存/评分纯文字，试读冷青蓝文字；无彩色徽标墙（可试读徽标已改纯文字）。
- [ ] **紫渐变/发光球/emoji 图标**：零容忍；流动渐变锁冷蓝青。图标一律 inline SVG。
- [ ] **居中千篇一律**：登录左品牌右表单、注册/空状态左对齐、空状态不套全宽卡不重复 Logo；整页 fade-up 已删（`animate-in` 只留 toast/菜单/聊天）。
- [ ] **截图验收**：桌面+移动逐页截图冷眼看密度/空/套娃/裁切，附修改前后对比；未验证项如实写。

## 设计资源仓借鉴（2026-12-30 浩哥转发 20 仓，核实后只借原则）

核实（GitHub API，未盲装未执行陌生代码）：Canvas UI/Motion Skills/scroll-craft/animate/Maple Mono(OFL)/Mona Sans(OFL)/Departure Mono/Pattern Craft/3dviz-pro-max 等真实存在；部分仓 API 限流未核 license、Figma-to-Code 路径 404，如实标注不引用。借：Dribbble 分屏「戏剧在艺术面板、表单列安静」+ Stripe 白卡于色带 + Mona Sans 字阶原则（中文仍系统黑体，不硬塞西文字体）+ Pattern Craft 纹理克制 + Morphicons 弹簧微交互原则（CSS transform 实现）+ Canvas UI 流动面原则（现有 CSS 流动，不引 WebGL 库）。不碰：React 组件硬塞 Vue、3D/CozyClay/ThreeUI 进交易页、Fluent Emoji 当图标、像素字体、App Store 截图/Figma 转码工具链。认证面 v2 据此重做：左流动艺术面+真实书封、右近白实底窄栈表单。

## 空间系统（2026-12-30 浩哥「空间感不到位、好多留白」定版）

审计结论：容器并不窄（原 1400px），空主要在纵向——Hero/认证面板过高、区块间距 40–56px 叠加、元素尺寸小撑不起面、次级页 max-w-5xl 居中两侧空。整改原则：**收纵向、放大主体、栅格填满**，不是把留白全删（去 AI 味三条的留白分区保留，但留白必须有内容承托）。

- **容器分档**：wide 1520px（导航/主区/页脚同轴 `.site-container`，边距 16/24/32）；content 1280（列表/详情栅格内）；reading 1152（个人中心/地址 `.reading-container`，禁用 max-w-5xl 居中）；认证 1240。1440 视口内容宽 ≥1370，两侧空 ≤35px/边。
- **间距阶梯**：section 32/40px（原 40–56 收紧）、block 20、card 16；首页区块 mt-7~10、详情区块 mt-7、空状态 py-10（原 py-14）、后台空态 py-7~9。任一屏纵向纯空白带 ≤48px（Hero 内部除外且须有书封/统计承托）。
- **主体放大**：Hero 桌面高 448–500（原 480–540）、主封面 190–248px、书架条 88px、标题 38px；商品卡书名 15px/价格 24px/内边距 14；详情同类封面 56px、标题 28px；购物车封面 96px；认证面板高 520（原 640）、书封 138–164px、表单栈 440/560。
- **密度分区**：门面（Hero/认证艺术面）疏但有真实书封+统计填充；交易（商品流/详情/购物车）密，工具栏桌面单带（排序+价格同行，xl 起）；后台紧凑行、空态不撑高。
- **可检查**：截图量三件事——①两侧边距 ②首屏内容占比（Hero+商品流须同屏露出）③任一卡片内容占卡面积 <50% 即不合格。移动端边距 16、Hero 高 560、双列商品不变。

## 2026-12-31 新增：AI 问书大对话、限时秒杀、领券中心、营销中心

### AI 问书 `/ai`
- 定位为「网页式工作台」而非放大版弹窗：桌面高度锁定一屏内（`.ai-workspace`，约 80vh、最高 860px），
  左侧 282px 对话记录、右侧主对话区；移动端侧栏改为抽屉，顶部保留历史入口。
- 工作区只保留一层容器（白色表面 + 1px hairline），内部不做卡片套卡片；侧栏用画布冷灰底区分层级；
  不铺流动渐变，不新增大面积阴影。
- 空状态：品牌 Logo + 一句主标题「今天想找一本什么书？」+ 四个真实可命中的快捷问题卡（计算机与 AI、习惯养成、运费与发货、免费试读）；
  无假统计、无 AI 生成插画。
- 消息：用户气泡墨黑右对齐；助手消息左对齐无边框，Markdown 正文 + 来源书目/试读/FAQ 链接用同一套 `AiSourceList`；
  底部只保留状态文字（知识库模式 / AI 检索增强），不把技术实现或模型名塞进正文。
- 输入框为单层圆角 16px 容器，高 44px 以上触控；Enter 发送、Shift+Enter 换行，发送中切换为「停止」；
  显示 0/500 字数与操作提示，不用假附件/语音按钮。
- 保留右下角小窗（`ChatWidget.vue`）尺寸与开启方式不变，小窗头部新增「大页面」入口且流式输出共用同一 SSE 客户端；
  `/ai` 页面隐藏小窗，避免与主输入框重叠。
- AI 回答中的来源推荐卡采用与商品卡一致的真实信息：书名、作者、价格、库存状态；无评价不编造评分，无封面不放假图。

### 限时秒杀 `/seckill`
- 页面标题与一句规则说明后直接进入活动卡，不做营销大横幅；活动卡横向布局：封面在左、标题/价格/进度/倒计时/按钮在右。
- 价格是绝对主角（28px 等宽数字），划线原价与「已抢 x/y」弱化为冷灰/冷青文字；进度条仅用冷灰填充，
  不使用红色火焰/闪电/爆炸贴纸或高饱和红色促销色。
- 状态用文字（抢购中 / 即将开始 / 已售罄 / 已结束），不堆叠彩色胶囊；按钮状态齐全且提交中禁用防重复点击。
- 空状态直说「暂时没有进行中的秒杀」，管理员显示「去运营台创建活动」、普通用户显示「去领券中心」，
  不虚构活动或倒计时。
- 秒杀规则在页尾用一句话说明「秒杀订单不叠加优惠券」；如后续规则变化，必须同步改文案与后端。

### 领券中心 `/coupons`
- 券卡为票券式左右分栏：左侧折后冷灰蓝底显示面值（¥20 / 8.5折）与门槛，右侧为名称、说明、有效期、按钮；
  左右用虚线分隔，不使用红色券面或金色渐变。
- 顶部 Tab 仅用下划线（领券中心 / 我的券包），我的券包内再用下划线筛选（全部/未使用/已使用/已过期），不套胶囊容器。
- 按钮依次表达：立即领取 / 再领一张（x/y）/ 已领取 x/y / 已领完 / 即将开抢 / 已过期；不可领取时按钮禁用并保留原因。
- 领券需登录，未登录点击引导登录并带 `redirect=/coupons`；空券包提示并给出返回领券中心入口。
- 购物车结算只增加一块简洁表单区（下拉选券 + 优惠金额 + 应付合计），不引入新页面；
  自动选最优可用券，用户可切为「不使用优惠券」，金额变动导致不满足门槛时自动取消选择。

### 运营台 · 营销中心 `/admin/marketing`
- 沿用后台紧凑行与白卡纪律；顶部两个下划线 Tab（秒杀活动 / 优惠券发放），桌面为「表单卡 + 列表」两栏，移动单列。
- 秒杀表单实时显示「预占后剩余库存」，避免运营误操作把普通库存挤占完；仅「即将开始」活动显示「关停并归还库存」。
- 优惠券表单按券类型切换标签：折扣券输入「折」（如 8.5），提交时换算成后端比例 0.85；不在界面暴露 0.85 这类内部存储值。
- 所有写操作有成功/失败 toast，提交中禁用按钮；只追加审计日志，不做入口修改/删除审计记录。

### 更新后的截图验收清单
- 首页桌面 1440×900 与移动 390×844：导航新增「秒杀 / 领券 / AI 问书」不挤压搜索框（移动进菜单）。
- `/ai` 桌面：工作区四边留白 16–32px，输入区始终在视口内；侧栏 282px 与主区 1px 分隔，问答滚动只发生在消息区。
- `/ai` 移动：侧栏可开合，欢迎标题与快捷问题不横向溢出；长 Markdown 文本不撑破布局。
- `/seckill`、`/coupons` 桌面与移动：卡片 / 票券左右分栏不重叠，按钮不被裁切，空态高度 ≤ 单屏。
- 每页检查：无红色、无紫色渐变、无 emoji 图标、无英文眉题、无假表单与假统计；后台无未完成占位。

### 本轮已知界面边界
- 秒杀页与券页暂无独立专题 Banner，依靠真实活动/券数据填充；空数据时显示空态，不补假内容。
- AI 大对话会话列表标题取首条问题截断，未做分组/重命名；移动端侧栏为覆盖式抽屉。
