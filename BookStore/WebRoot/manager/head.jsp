<%@ page language="java" pageEncoding="UTF-8"%>
<%@ taglib uri="http://java.sun.com/jsp/jstl/core" prefix="c"%>
<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>后台管理 · 网上书店</title>
<link rel="stylesheet" href="${pageContext.request.contextPath}/assets/css/bookstore.css">
</head>
<body>
<jsp:include page="/client/_nav.jsp"/>
<main class="wrap"><section class="hero"><h1>网站后台管理</h1>
<p><a class="btn btn-primary" href="${pageContext.request.contextPath}/manager.jsp">进入运营台</a></p></section></main>
<jsp:include page="/client/_foot.jsp"/>
</body>
</html>
