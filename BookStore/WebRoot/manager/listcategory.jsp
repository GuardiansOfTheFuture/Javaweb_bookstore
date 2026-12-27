<%@ page language="java" pageEncoding="UTF-8"%>
<%@ taglib uri="http://java.sun.com/jsp/jstl/core" prefix="c"%>
<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>后台 · 分类信息 · 网上书店</title>
<link rel="stylesheet" href="${pageContext.request.contextPath}/assets/css/bookstore.css">
</head>
<body>
<jsp:include page="/client/_nav.jsp"/>
<main class="wrap"><div class="admin"><jsp:include page="/manager/_nav.jsp"/>
<section class="card" style="margin:0"><h2>分类信息</h2>
  <div class="table-wrap"><table class="data">
    <tr><th>分类名称</th><th>分类描述</th></tr>
    <c:forEach var="c" items="${categories}"><tr><td>${c.name}</td><td>${c.description}</td></tr></c:forEach>
  </table></div>
  <c:if test="${empty categories}"><div class="empty"><div class="big">🗂️</div>还没有分类。</div></c:if>
  <p><a class="btn btn-primary" href="${pageContext.request.contextPath}/manager/addcategory.jsp">添加分类</a></p></section></div></main>
<jsp:include page="/client/_foot.jsp"/>
</body>
</html>
