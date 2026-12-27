<%@ page language="java" pageEncoding="UTF-8"%>
<%@ taglib uri="http://java.sun.com/jsp/jstl/core" prefix="c"%>
<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>后台 · 添加图书 · 网上书店</title>
<link rel="stylesheet" href="${pageContext.request.contextPath}/assets/css/bookstore.css">
</head>
<body>
<jsp:include page="/client/_nav.jsp"/>
<main class="wrap"><div class="admin"><jsp:include page="/manager/_nav.jsp"/>
<section class="card" style="margin:0"><h2>添加图书</h2>
  <form action="${pageContext.request.contextPath}/manager/BookServlet?method=add" method="post" enctype="multipart/form-data">
    <label class="field"><span>图书名称</span><input class="input" type="text" name="name" required></label>
    <label class="field"><span>作者</span><input class="input" type="text" name="author" required></label>
    <label class="field"><span>售价（元）</span><input class="input" type="number" step="0.01" min="0" name="price" required></label>
    <label class="field"><span>封面图片</span><input class="input" type="file" name="file" accept="image/*"></label>
    <label class="field"><span>图书描述</span><textarea class="input" rows="4" name="description"></textarea></label>
    <label class="field"><span>所属分类</span><select class="input" name="category_id">
      <c:forEach var="c" items="${categories}"><option value="${c.id}">${c.name}</option></c:forEach>
    </select></label>
    <button class="btn btn-primary" type="submit">提交</button>
    <button class="btn" type="reset">清空</button>
  </form></section></div></main>
<jsp:include page="/client/_foot.jsp"/>
</body>
</html>
