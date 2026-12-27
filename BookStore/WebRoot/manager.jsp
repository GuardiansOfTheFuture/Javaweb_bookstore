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
<main class="wrap">
  <section class="hero"><span class="badge">后台管理</span><h1>书店运营台</h1>
  <p>管理分类、图书与订单。提醒：后台暂无登录鉴权，请勿直接暴露公网（鉴权在后续计划）。</p></section>
  <div class="admin"><jsp:include page="/manager/_nav.jsp"/>
    <section class="book-grid" style="grid-template-columns:repeat(auto-fill,minmax(220px,1fr))">
      <article class="book-card"><div class="book-body"><h3 class="book-title">分类管理</h3>
        <p class="book-desc">添加与查看图书分类。</p>
        <div class="book-foot"><a class="btn btn-primary btn-sm" href="${pageContext.request.contextPath}/manager/CategoryServlet?method=listall">查看分类</a></div></div></article>
      <article class="book-card"><div class="book-body"><h3 class="book-title">图书管理</h3>
        <p class="book-desc">上架新书、查看全部图书。</p>
        <div class="book-foot"><a class="btn btn-primary btn-sm" href="${pageContext.request.contextPath}/manager/BookServlet?method=list">查看图书</a></div></div></article>
      <article class="book-card"><div class="book-body"><h3 class="book-title">订单管理</h3>
        <p class="book-desc">处理未发货订单、确认发货。</p>
        <div class="book-foot"><a class="btn btn-primary btn-sm" href="${pageContext.request.contextPath}/manager/ListOrderServlet?state=false">未发货订单</a></div></div></article>
    </section>
  </div>
</main>
<jsp:include page="/client/_foot.jsp"/>
</body>
</html>
