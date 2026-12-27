<%@ page language="java" pageEncoding="UTF-8"%>
<%@ taglib uri="http://java.sun.com/jsp/jstl/core" prefix="c"%>
<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>首页 · 网上书店</title>
<link rel="stylesheet" href="${pageContext.request.contextPath}/assets/css/bookstore.css">
</head>
<body>
<jsp:include page="/client/_nav.jsp"/>
<main class="wrap">
  <section class="hero">
    <span class="badge">知识库 + AI 荐书</span>
    <h1>把好书，带回家</h1>
    <p>按分类逛逛，或点右下角 AI 荐书助手：它先查书店知识库，再给你靠谱的推荐。</p>
  </section>
  <div class="layout">
    <aside class="side"><h3>图书分类</h3><ul>
      <li><a href="${pageContext.request.contextPath}/client/IndexServlet?method=getAll">全部图书</a></li>
      <c:forEach var="category" items="${categories}">
        <li><a href="${pageContext.request.contextPath}/client/IndexServlet?method=listBookWithCategory&category_id=${category.id}">${category.name}</a></li>
      </c:forEach>
    </ul></aside>
    <section>
      <c:if test="${empty page.list}"><div class="empty"><div class="big">📚</div>这个分类暂时还没有书，换个分类逛逛，或让 AI 助手帮你找。</div></c:if>
      <div class="book-grid">
      <c:forEach var="book" items="${page.list}">
        <article class="book-card">
          <img class="book-cover" src="${pageContext.request.contextPath}/images/${book.image}" alt="${book.name} 封面" loading="lazy"
               onerror="this.src='${pageContext.request.contextPath}/images/demo-cover.svg'">
          <div class="book-body">
            <h3 class="book-title">${book.name}</h3>
            <p class="book-author">${book.author}</p>
            <p class="book-desc">${book.description}</p>
            <div class="book-foot">
              <span class="price"><small>¥</small>${book.price}</span>
              <a class="btn btn-primary btn-sm" href="${pageContext.request.contextPath}/client/BuyServlet?bookid=${book.id}">加入购物车</a>
            </div>
          </div>
        </article>
      </c:forEach>
      </div>
      <nav class="pager">
        <span>第 ${page.pagenum} / ${page.totalpage} 页 · 共 ${page.totalrecord} 本</span>
        <c:forEach var="pagenum" begin="${page.startpage}" end="${page.endpage}">
          <c:choose>
            <c:when test="${pagenum==page.pagenum}"><span class="cur">${pagenum}</span></c:when>
            <c:otherwise><a href="${pageContext.request.contextPath}/client/IndexServlet?method=${param.method}&pagenum=${pagenum}&category_id=${param.category_id}">${pagenum}</a></c:otherwise>
          </c:choose>
        </c:forEach>
      </nav>
    </section>
  </div>
</main>
<jsp:include page="/client/_foot.jsp"/>
</body>
</html>
