# Javaweb_bookstore 网上书店

[![CI](https://github.com/GuardiansOfTheFuture/Javaweb_bookstore/actions/workflows/ci.yml/badge.svg)](https://github.com/GuardiansOfTheFuture/Javaweb_bookstore/actions/workflows/ci.yml)

一个经典的 Java Web 课程项目：用 Servlet + JSP + JavaBean、按 MVC 分层模拟一个网上书店，包含前台购书与后台管理两部分。工程为 MyEclipse/Eclipse 风格的动态 Web 工程（工程目录在 `BookStore/` 下），依赖 jar 直接放在 `WEB-INF/lib/`，没有 Maven/Gradle 构建文件。

## 功能

### 前台（`web.client` + `WebRoot/client/`）

- 图书浏览：首页分页列出全部图书，也可按分类筛选（`IndexServlet?method=getAll` / `method=listBookWithCategory`）。
- 用户注册、登录、退出（`RegisterServlet` / `LoginServlet` / `LoginOutServlet`）。
- 购物车：把图书加入购物车并查看购物车（`BuyServlet`、`client/listcart.jsp`）。
- 下单：登录后提交订单生成订单与订单项（`OrderServlet`）。
- 我的订单：查看自己的订单列表与订单详情（`ClientListOrderServlet` / `ClientOrderDetailServlet`）。

### 后台（`web.manager` + `WebRoot/manager/`）

- 分类管理：添加分类、查看分类列表（`CategoryServlet`）。
- 图书管理：添加图书（含封面图片上传，图片保存到 Web 应用的 `/images` 目录）、分页查看图书列表（`BookServlet`）。
- 订单管理：按发货状态（未发货/已发货）查看订单、查看订单详情、确认发货（`ListOrderServlet` / `OrderDetailServlet` / `ConfirmOrderServlet`）。

### 通用

- 全站过滤器：字符编码过滤（`CharactorEncodingFilter`）与 HTML 转义过滤（`HtmlFilter`），在 `web.xml` 中对 `/*` 生效。

## 架构与目录

MVC 分层：JSP 负责视图，Servlet 负责控制，`service` 层组织业务，`dao` 层用 Commons DBUtils 访问 MySQL，`domain` 为 JavaBean 实体。

```text
Javaweb_bookstore/
├── README.md
├── LICENSE
├── sql/
│   └── bookstore.sql            # 建库建表脚本（UTF-8，由 BookStore/readme.txt 抽取）
└── BookStore/                   # MyEclipse/Eclipse 动态 Web 工程
    ├── .project / .classpath    # Eclipse 工程描述（编译输出到 WebRoot/WEB-INF/classes）
    ├── readme.txt               # 原开发记录（GBK 编码，含原始建表 SQL）
    ├── src/
    │   ├── domain/              # 实体：Book、Cart、CartItem、Category、Order、OrderItem、Page、User
    │   ├── dao/                 # DAO 接口：BookDao、CategoryDao、OrderDao、UserDao
    │   ├── dao/impl/            # DAO 实现（Commons DBUtils）
    │   ├── service/impl/        # 业务层：BusinessService 接口与实现
    │   ├── web/client/          # 前台 Servlet（8 个：Index/Buy/Order/Register/Login/LoginOut 等）
    │   ├── web/manager/         # 后台 Servlet（5 个：Book/Category/ListOrder/OrderDetail/ConfirmOrder）
    │   ├── filter/              # CharactorEncodingFilter、HtmlFilter
    │   ├── utils/               # DaoFactory、JdbcUtils（c3p0 数据源）、WebUtils
    │   └── c3p0-config.xml      # c3p0 连接池配置（部署前改成自己的数据库账号）
    └── WebRoot/                 # Web 根目录（部署时即 Web 应用根）
        ├── index.jsp            # 前台首页（frameset：client/head.jsp + 图书列表）
        ├── manager.jsp          # 后台首页（frameset：manager/head.jsp + left.jsp + right.jsp）
        ├── message.jsp          # 通用提示页
        ├── client/              # 前台 JSP（head/body/listcart/register/订单列表与详情）
        ├── manager/             # 后台 JSP（分类/图书/订单的添加与列表页）
        └── WEB-INF/
            ├── web.xml          # Servlet 3.0，显式声明 13 个 Servlet 与 2 个 Filter
            ├── lib/             # 依赖 jar（见下表）
            └── classes/         # 编译输出目录（.class 不入库，本地编译生成）
```

## 技术栈与版本

以下版本均按仓库内实际文件记录（工程 facet、`.classpath` 与 `WEB-INF/lib/` 中的 jar 文件名），不是推荐版本：

| 组件 | 仓库内版本/说明 |
| --- | --- |
| Java | 工程 facet 为 Java 1.6（`BookStore/.settings/org.eclipse.wst.common.project.facet.core.xml`、`.classpath` 中 JRE 容器为 JavaSE-1.6） |
| Servlet / JSP | `web.xml` 为 Servlet 3.0（`javax.servlet` 命名空间）；JSTL facet 1.2.1 |
| 数据库 | MySQL，库名 `bookstore`（见 `sql/bookstore.sql` 与 c3p0 的 JDBC URL） |
| MySQL 驱动 | `mysql-connector-j-8.0.33.jar`（2026-12-27 由 5.1.26 升级，真跑验证旧驱动连不上 MySQL 8），驱动类 `com.mysql.cj.jdbc.Driver` |
| 连接池 | c3p0 `c3p0-0.9.5.1.jar` + `mchange-commons-java-0.2.10.jar` |
| 数据访问 | Commons DBUtils `commons-dbutils-1.6.jar` |
| 文件上传 | Commons FileUpload `commons-fileupload-1.3.1.jar` + `commons-io-2.4.jar` |
| 其他 jar | `commons-beanutils-1.9.2.jar`、`commons-logging-1.2.jar`、`jstl.jar`、`standard.jar` |

## 本地部署

> 说明：本仓库当前没有 Maven/Gradle，也没有随附 Tomcat 配置。以下步骤按工程的实际结构写（MyEclipse/Eclipse 导入或手动编译部署到 Servlet 容器）；维护环境无 Java，未做编译运行实测，步骤请以本地实际环境为准微调。

### 1. 准备环境

- JDK（工程按 Java 1.6 配置；用较新 JDK 时可能需要在 IDE 中调整编译级别与 JRE 容器）。
- MySQL 数据库。
- 支持 Servlet 3.0 的容器，如 Tomcat 7/8/9（注意：本项目是 `javax.servlet` 命名空间，Tomcat 10 及以上改用 `jakarta.servlet`，不能直接部署）。
- MyEclipse/Eclipse（可选，也可手动编译，见第 4 步）。

### 2. 建库建表

执行仓库根目录下的建表脚本（UTF-8，共 5 张表：`category`、`book`、`user`、`orders`、`orderitem`）：

```bash
mysql -u <你的MySQL用户名> -p < sql/bookstore.sql
```

脚本会创建 `bookstore` 库并建表，不含任何账号口令。原始 SQL 出自 `BookStore/readme.txt`（GBK 编码）。

### 3. 修改数据库连接配置

编辑 `BookStore/src/c3p0-config.xml`，把其中的 JDBC URL、用户名、口令改成你自己的本地配置（占位示例，不要把真实口令提交到仓库）：

```xml
<property name="driverClass">com.mysql.cj.jdbc.Driver</property>
<property name="jdbcUrl">jdbc:mysql://localhost:3306/bookstore</property>
<property name="user">你的MySQL用户名</property>
<property name="password">你的MySQL口令</property>
```

注意：`BookStore/WebRoot/WEB-INF/classes/c3p0-config.xml` 是编译输出目录里的一份拷贝。经 IDE 构建时以 `src/` 下的为准并会覆盖输出目录；若手动部署 `WebRoot`，则需改 `WEB-INF/classes/` 下的那份。

### 4. 编译并部署

方式一（IDE）：在 MyEclipse/Eclipse 中导入 `BookStore/` 工程，确认 `.classpath` 中的 jar 与 JRE 容器无误，构建后将工程部署到 Tomcat（上下文路径通常为工程名，如 `/BookStore`）。

方式二（手动）：把 `BookStore/src/` 下的 Java 源码编译到 `BookStore/WebRoot/WEB-INF/classes/`（classpath 需包含 `WEB-INF/lib/` 下全部 jar 与容器的 Servlet API，如 Tomcat 的 `servlet-api.jar`），并确保 `c3p0-config.xml` 也在 `WEB-INF/classes/` 下；然后把 `BookStore/WebRoot/` 作为 Web 应用部署到 Tomcat（例如复制/链接为 `webapps/BookStore`，或打成 WAR）。图书封面上传会写入 Web 应用的 `/images` 目录，该目录仓库中不存在，部署后需保证容器对它有写权限（必要时手动创建）。

### 5. 访问入口

以下以上下文路径 `/BookStore`、Tomcat 默认端口 8080 为例；实际路径以你的部署名为准：

- 前台首页：`http://localhost:8080/BookStore/index.jsp`
  （`web.xml` 的 welcome-file 已指向 `index.jsp`，直接访问上下文根路径即可；首页框架会加载 `client/head.jsp` 与 `/client/IndexServlet?method=getAll` 的图书列表。）
- 后台首页：`http://localhost:8080/BookStore/manager.jsp`

首次使用时数据库是空的：先到后台添加分类与图书，前台才能浏览、加购物车；前台下单前需先注册并登录。

## AI 对话 + 知识库（进行中）

给书店加 AI 客服/荐书助手：能聊书、查库存、推荐书单，回答先查知识库再生成（RAG 思路），答不上就说不知道、不编造库存价格。分三步推进，每步 CI 验证后合入：

1. **知识库数据与检索接口（已完成）**：书目事实实时读现有 `book` 表（不复制一份，避免价格/简介漂移），常见问题为代码内种子数据（`ai.KnowledgeBase`，暂无 FAQ 表与后台编辑，后续可迁表、接口不变）。检索入口：
   `GET /client/KnowledgeSearchServlet?q=关键词&limit=5`，返回 JSON `{query, message, books:[{id,name,author,price,stock,description,score}], faqs:[{question,answer,score}]}`；空查询/超长查询返回 400 人话提示，无命中返回空列表加兜底话术，异常只回通用提示不泄露内部信息。注：`book` 表目前没有库存列，`stock` 恒为 `null` 表示未知，AI 不得编造库存；加库存列后在此字段填充。
2. **对话接口（下一步）**：检索增强 + 大模型生成 + 兜底（没配 Key 或模型不可用时人话提示、回退为检索结果列表，不白屏）。大模型 API Key 只从环境变量读取、绝不写进仓库：`BOOKSTORE_AI_API_KEY`（必填），可选 `BOOKSTORE_AI_BASE_URL`、`BOOKSTORE_AI_MODEL` 指定兼容 OpenAI 接口的服务与模型。
3. **前端聊天窗 UI（已上线检索版）**：前台右下角「AI 荐书助手」聊天窗（`assets/js/bookstore.js`）已接知识库检索接口，能按书名/作者/主题查书与 FAQ 并结构化展示；大模型对话接口（第 2 步）上线后只换 fetch 目标，UI 契约不变。


## 已知局限（如实记录，后续逐步改进）

- **用户口令哈希存储**：注册时口令以 PBKDF2-HmacSHA256（随机盐，`utils.PasswordHasher`）存入 `user.password varchar(255)`，登录按哈希校验；旧库的明文行会在用户下次登录成功后自动升级为哈希。已有旧库需先执行 `ALTER TABLE user MODIFY password varchar(255) NOT NULL;`（见 `sql/bookstore.sql` 注释）。
- **后台无登录鉴权**：`web.xml` 只有编码与 HTML 过滤器，后台页面与 Servlet 没有管理员登录拦截，知道 URL 即可访问。不要直接暴露到公网。
- **数据库口令硬编码在配置文件中**：`c3p0-config.xml`（含 `WEB-INF/classes/` 下的拷贝）里写死了本地示例账号口令；部署时务必改成自己的，并避免把真实口令提交入库。后续计划改为示例配置 + 本地配置不入库。
- **驱动已升级、其余依赖偏旧**：MySQL Connector/J 已于 2026-12-27 升到 8.0.33（`com.mysql.cj.jdbc.Driver`，JDBC URL 带 useSSL/时区/编码参数）；c3p0 0.9.5.1 等仍为多年前的版本，后续换 HikariCP。
- **无构建工具**：依赖 jar 手工放在 `WEB-INF/lib/`，编译靠 IDE 工程配置；`.class` 编译产物已不再入库（见 `.gitignore`），克隆后需自行编译。
- ~~页面为 frameset 布局~~（2026-12-27 已改版，见下「UI 现代化与技术换代」）。
- **原开发记录为 GBK 编码**：`BookStore/readme.txt` 在 UTF-8 环境打开会乱码；其中建表 SQL 已抽为 UTF-8 的 `sql/bookstore.sql`，原文件保留备查。
- 无自动化测试；CI（`.github/workflows/ci.yml`，2026-12-26 新增）用 JDK 8 以 GBK 编码编译全部 Java 源码并校验 `web.xml`/`c3p0-config.xml`，但不启动 Tomcat/MySQL 做运行验证。下单链路已加空购物车与图书不存在的人话提示（`OrderServlet`/`BuyServlet`）。

## UI 现代化与技术换代（2026-12-27 里程碑）

老技术现状：HTML 4.01 frameset 分帧、内联样式、表格排版；Java facet 1.6、
Servlet 3.0（javax）、MySQL 驱动 5.1.26、c3p0 0.9.5.1、jar 手放 `WEB-INF/lib`、无构建工具。
本轮已换（小步可验证，不一口吃成胖子）：

- **视图层换代**：去掉 frameset，全部核心页改 HTML5 语义化 + 统一设计系统
  `BookStore/WebRoot/assets/css/bookstore.css`（CSS 变量、Grid/Flex 卡片布局、
  响应式断点、`prefers-color-scheme` 深色模式、空状态、现代按钮/表单/表格）；
  共享导航/页脚片段 `client/_nav.jsp`、`client/_foot.jsp`、`manager/_nav.jsp`，
  消除每页复制内联样式。覆盖首页/书目、购物车、注册登录、我的订单与明细、
  后台运营台与分类/图书/订单管理、提示页。
- **AI 聊天窗**：`assets/js/bookstore.js` 原生 JS（无 jQuery）fetch 知识库检索接口，
  悬浮入口 + 对话面板，报错人话兜底。
- **演示封面**：`WebRoot/images/demo-*.svg` 为演示书目生成的 SVG 封面，缺图自动回退占位图。

还剩什么（下一步换代路线，按序小步推进）：

1. Maven 化（`pom.xml` 管依赖）→ 依赖升新版：连接池换 HikariCP、FileUpload/BeanUtils 升新版或移除（MySQL Connector/J 8.0.33 已于 2026-12-27 升级）。
2. JDK 基线升 17/21（CI 先行），Servlet 容器保持 Tomcat 9（javax）；
   再评估迁 Jakarta（Tomcat 10+）或 Spring Boot 前后端分离（大步，单独立项）。
3. c3p0 配置示例化、口令外置环境变量；后台鉴权拦截。
4. 前端构建化（Vite + 组件化）与大模型对话接口（AI 第 2 步）。

## 演示数据（demo 假数据）

明确标注 demo、与真实数据隔离（所有 id 以 `demo-` 开头），不含真实个人信息/密钥：

```bash
mysql -u <用户> -p < sql/bookstore.sql      # 建表
mysql -u <用户> -p bookstore < sql/demo-seed.sql   # 导入演示数据（幂等，可重复执行）
mysql -u <用户> -p bookstore < sql/demo-cleanup.sql # 一键清理全部 demo 数据
```

内容：4 个分类、12 本演示书（含 SVG 封面）、演示账号 `demo / demo123456`
（口令 PBKDF2 哈希存储，仅演示勿用于生产）、2 笔演示订单（一已发货一未发货）。

## 后续计划

1. AI 对话接口（第 2 步）：检索增强 + 大模型生成 + 无 Key 兜底。
2. Maven 化与依赖换代（见上路线 1–2）。
3. 安全补强：后台鉴权拦截（口令哈希存储已完成）。

## 许可证

[MIT](LICENSE) © 2026 陈浩
