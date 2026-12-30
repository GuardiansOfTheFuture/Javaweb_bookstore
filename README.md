# Folio Bookstore 纸间书店

[![CI](https://github.com/GuardiansOfTheFuture/folio-bookstore/actions/workflows/ci.yml/badge.svg)](https://github.com/GuardiansOfTheFuture/folio-bookstore/actions/workflows/ci.yml)

Folio Bookstore（纸间书店）是一个前后端分离的在线书店系统，覆盖图书浏览与检索、购物车、下单与订单流转、会员中心、读者评价、收藏、收货地址、站内通知和缺货到货提醒等业务流程，同时提供基于本店知识库的 AI 荐书助手与后台运营管理功能。

当前版本由 `backend/` 与 `frontend/` 组成；`BookStore/` 为旧 Servlet/JSP 工程，仅保留兼容。

> 演示账号：`demo / demo123456`（仅用于本地演示；H2 演示库重启后恢复初始数据）

## 界面预览

以下截图来自当前版本的本地运行实例（H2 演示 profile，视口 1440 × 900）：

| 首页 · 主题轮播与精选书目 | 图书详情 · 库存、试读与相关推荐 |
| :---: | :---: |
| [![首页](docs/screenshots/01-home.png)](docs/screenshots/01-home.png) | [![图书详情](docs/screenshots/02-book-detail.png)](docs/screenshots/02-book-detail.png) |
| **AI 荐书助手 · 基于本店知识库的问答** | **后台运营台 · 数据概览与库存预警** |
| [![AI 荐书助手](docs/screenshots/03-ai-assistant.png)](docs/screenshots/03-ai-assistant.png) | [![后台运营台](docs/screenshots/04-admin.png)](docs/screenshots/04-admin.png) |

## 核心功能

- **书店前台**：图书浏览、分类与关键词检索、价格/评分排序、试读、购物车、下单、订单查询与状态流转。
- **会员中心**：登录注册、收藏、读者评价、收货地址、站内通知、缺货到货提醒。
- **AI 荐书助手**：以本店书目、启用的 FAQ 与公开 10% 试读内容为知识库，支持 RAG 问答与语义召回；未配置 API Key 时自动使用本地知识库回答。
- **运营后台**：图书/分类/FAQ 管理、订单发货、库存预警与一键补货、操作审计、订单 CSV 导出。

## 技术栈

| 层次 | 技术 |
| --- | --- |
| 前端 | Vue 3、Vite、TypeScript、Vue Router、Pinia、Tailwind CSS |
| 后端 | Spring Boot 3.3、Java 17、Maven、Spring Data JPA、HikariCP |
| 数据库 | MySQL 8（生产）、H2（演示与测试） |
| AI | 阿里云百炼 MaaS、DeepSeek v4.1 Flash、Qwen Embedding、知识库 RAG |
| 测试与构建 | JUnit 5、Mockito、MockMvc、vue-tsc、Vite、GitHub Actions |

## 部署说明

### 环境要求

- JDK 17+
- Maven 3.9+
- Node.js 18+ 与 npm
- MySQL 8（仅生产部署需要）

### 方式一：H2 演示（无需 MySQL）

```bash
# 终端 1：启动后端，默认监听 8080
cd backend
mvn spring-boot:run -Dspring-boot.run.profiles=h2

# 终端 2：启动前端开发服务器，默认监听 5173
cd frontend
npm install
npm run dev
```

访问 http://127.0.0.1:5173 。H2 profile 会自动建表并写入演示书目、FAQ、试读内容与演示账号。

### 方式二：MySQL 生产部署

**1. 初始化数据库**

```bash
mysql -u root -p < sql/bookstore.sql

# 可选：导入演示数据（演示账号 demo / demo123456）
mysql -u root -p bookstore < sql/demo-seed.sql
```

**2. 配置环境变量**

```powershell
# PowerShell 示例
$env:BOOKSTORE_DB_URL = "jdbc:mysql://127.0.0.1:3306/bookstore?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai&characterEncoding=utf8"
$env:BOOKSTORE_DB_USER = "root"
$env:BOOKSTORE_DB_PASSWORD = "your-password"
$env:BOOKSTORE_ADMIN_USERS = "demo"
```

Linux/macOS 使用对应的 `export` 命令即可。常用配置：

| 变量 | 说明 |
| --- | --- |
| `BOOKSTORE_DB_URL` | MySQL JDBC 连接地址 |
| `BOOKSTORE_DB_USER` / `BOOKSTORE_DB_PASSWORD` | 数据库账号与口令 |
| `BOOKSTORE_ADMIN_USERS` | 管理员用户名，多个用逗号分隔 |
| `BOOKSTORE_AI_MODEL` | 对话模型，默认 `deepseek-v4.1-flash` |
| `BOOKSTORE_AI_REASONING_EFFORT` | 思考档位，默认最低档 `minimal` |
| `BOOKSTORE_AI_BASE_URL` | AI 接口地址，默认已指向阿里云百炼 MaaS |
| `SERVER_PORT` | 后端端口，默认 `8080` |

**3. 构建并启动**

```bash
cd frontend
npm install
npm run build
cd ../backend
mvn -B package -DskipTests
java -jar target/bookstore-backend-1.0.0.jar
```

访问 http://127.0.0.1:8080 。后端会直接托管前端构建产物；如果从其他目录启动，可通过 `BOOKSTORE_FRONTEND_DIR` 指定 `frontend/dist` 的绝对路径。

### AI 配置

AI 默认接入阿里云百炼 MaaS：

- 对话主模型：`deepseek-v4.1-flash`
- 降级模型：`deepseek-v4.1-flash-1214`
- Embedding 模型：`qwen3.7-text-embedding-flash`
- 思考档位：`reasoning_effort = minimal`（最低档）

API Key 只从环境变量读取，优先使用系统用户环境变量 `ALI-KEY`，兼容 `ALI_KEY` 与旧名 `BOOKSTORE_AI_API_KEY`。未配置 Key 时，AI 对话自动退回本地知识库回答，不发起任何外部模型请求。

## 测试

```bash
cd backend && mvn -B test
cd frontend && npm run build
```

## 许可证

[MIT](LICENSE) © 2026 陈浩
