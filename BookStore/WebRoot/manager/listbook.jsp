<%@ page language="java" pageEncoding="UTF-8"%>
<%@ taglib uri="http://java.sun.com/jsp/jstl/core" prefix="c"%>
<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>后台 · 图书信息 · 网上书店</title>
<link rel="stylesheet" href="${pageContext.request.contextPath}/assets/css/bookstore.css">
</head>
<body>
<jsp:include page="/client/_nav.jsp"/>
<main class="wrap"><div class="admin"><jsp:include page="/manager/_nav.jsp"/>
<section class="card" style="margin:0"><h2>图书信息</h2>
  <div class="table-wrap"><table class="data">
    <tr><th>图书名称</th><th>作者</th><th>价格</th><th>封面</th><th>描述</th></tr>
    <c:forEach var="book" items="${page.list}">
      <tr><td>${book.name}</td><td>${book.author}</td><td>¥${book.price}</td>
      <td><a href="${pageContext.request.contextPath}/images/${book.image}">查看</a></td><td>${book.description}</td></tr>
    </c:forEach>
  </table></div>
  <c:if test="${empty page.list}"><div class="empty"><div class="big">📚</div>还没有图书，先添加一本吧。</div></c:if>
  <nav class="pager"><span>第 ${page.pagenum} / ${page.totalpage} 页 · 共 ${page.totalrecord} 本</span>
    <c:forEach var="pagenum" begin="${page.startpage}" end="${page.endpage}">
      <a href="${pageContext.request.contextPath}/manager/BookServlet?method=list&pagenum=${pagenum}">${pagenum}</a>
    </c:forEach></nav>
  <p><a class="btn btn-primary" href="${pageContext.request.contextPath}/manager/BookServlet?method=addUI">添加图书</a></p></section></div></main>
<jsp:include page="/client/_foot.jsp"/>
</body>
</html>
