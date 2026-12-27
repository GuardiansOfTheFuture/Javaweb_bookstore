<%@ page language="java" pageEncoding="UTF-8"%>
<%@ taglib uri="http://java.sun.com/jsp/jstl/core" prefix="c"%>
<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>后台 · 添加分类 · 网上书店</title>
<link rel="stylesheet" href="${pageContext.request.contextPath}/assets/css/bookstore.css">
</head>
<body>
<jsp:include page="/client/_nav.jsp"/>
<main class="wrap"><div class="admin"><jsp:include page="/manager/_nav.jsp"/>
<section class="card" style="margin:0"><h2>添加分类</h2>
  <form action="${pageContext.request.contextPath}/manager/CategoryServlet?method=add" method="post">
    <label class="field"><span>分类名称</span><input class="input" type="text" name="name" required></label>
    <label class="field"><span>分类描述</span><textarea class="input" rows="4" name="description"></textarea></label>
    <button class="btn btn-primary" type="submit">添加</button>
  </form></section></div></main>
<jsp:include page="/client/_foot.jsp"/>
</body>
</html>
