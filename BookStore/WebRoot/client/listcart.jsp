<%@ page language="java" pageEncoding="UTF-8"%>
<%@ taglib uri="http://java.sun.com/jsp/jstl/core" prefix="c"%>
<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>购物车 · 网上书店</title>
<link rel="stylesheet" href="${pageContext.request.contextPath}/assets/css/bookstore.css">
</head>
<body>
<jsp:include page="/client/_nav.jsp"/>
<main class="wrap"><div class="card">
  <h2>购物车</h2>
  <c:if test="${user==null}"><div class="empty"><div class="big">🔐</div>请先登录，再查看购物车。<p><a class="btn btn-primary" href="${pageContext.request.contextPath}/client/register.jsp">去注册</a></p></div></c:if>
  <c:if test="${user!=null}">
    <c:if test="${empty cart.map}"><div class="empty"><div class="big">🛒</div>购物车还是空的，去挑一本好书吧。<p><a class="btn btn-primary" href="${pageContext.request.contextPath}/client/IndexServlet?method=getAll">去选书</a></p></div></c:if>
    <c:if test="${not empty cart.map}">
    <div class="table-wrap"><table class="data">
      <tr><th>书名</th><th>作者</th><th>单价</th><th>数量</th><th>小计</th></tr>
      <c:forEach var="me" items="${cart.map}">
        <tr><td>${me.value.book.name}</td><td>${me.value.book.author}</td>
        <td>¥${me.value.book.price}</td><td>${me.value.quantity}</td><td>¥${me.value.price}</td></tr>
      </c:forEach>
    </table></div>
    <div class="total-row"><span class="total">总价 <b>¥${cart.price}</b></span>
      <a class="btn btn-primary" href="${pageContext.request.contextPath}/client/OrderServlet">提交订单</a></div>
    </c:if>
  </c:if>
</div></main>
<jsp:include page="/client/_foot.jsp"/>
</body>
</html>
