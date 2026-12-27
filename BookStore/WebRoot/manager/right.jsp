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
<main class="wrap"><div class="admin"><jsp:include page="/manager/_nav.jsp"/>
<section class="card" style="margin:0"><h2>欢迎使用后台管理</h2><p>管理分类、图书与订单。</p></section></div></main>
<jsp:include page="/client/_foot.jsp"/>
</body>
</html>
