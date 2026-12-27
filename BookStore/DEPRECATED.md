# ⚠️ 本目录已标记退役（Deprecated）

本目录是原 Servlet 3.0 + JSP + c3p0 + DBUtils 工程（JDK 8 / GBK 源码），**保留仅用于兼容与回滚**，不再接收新功能开发。

- 新后端：`../backend/`（Spring Boot 3 + JDK 17 + Spring Data JPA + Maven）
- 新前端：`../frontend/`（Vue 3 + Vite + TypeScript + Tailwind CSS）
- 新架构说明、环境变量、迁移清单与退役步骤：见仓库根 `README.md`

注意：旧后台没有管理员鉴权，请勿公网部署本工程；新后端通过 `BOOKSTORE_ADMIN_USERS` 与 Bearer 令牌保护 `/api/admin/**`。
