<%@ page language="java" pageEncoding="UTF-8"%>
<%@ taglib uri="http://java.sun.com/jsp/jstl/core" prefix="c"%>
<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>欢迎 · 网上书店</title>
<link rel="stylesheet" href="${pageContext.request.contextPath}/assets/css/bookstore.css">
</head>
<body>
<jsp:include page="/client/_nav.jsp"/>
<main class="wrap"><section class="hero">
  <span class="badge">AI 荐书助手已上线</span>
  <h1>欢迎来到网上书店</h1>
  <p><c:if test="${user!=null}">${user.username}，</c:if>挑一本好书，或者点右下角让 AI 助手按书名、作者帮你找。</p>
  <p style="margin-top:18px"><a class="btn btn-primary" href="${pageContext.request.contextPath}/client/IndexServlet?method=getAll">开始选书</a>
  <a class="btn" href="${pageContext.request.contextPath}/client/listcart.jsp">查看购物车</a></p>
</section></main>
<jsp:include page="/client/_foot.jsp"/>
</body>
</html>
