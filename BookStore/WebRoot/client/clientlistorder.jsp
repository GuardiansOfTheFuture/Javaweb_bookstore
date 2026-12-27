<%@ page language="java" pageEncoding="UTF-8"%>
<%@ taglib uri="http://java.sun.com/jsp/jstl/core" prefix="c"%>
<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>我的订单 · 网上书店</title>
<link rel="stylesheet" href="${pageContext.request.contextPath}/assets/css/bookstore.css">
</head>
<body>
<jsp:include page="/client/_nav.jsp"/>
<main class="wrap"><div class="card"><h2>我的订单</h2><div class="table-wrap"><table class="data">
      <tr><th>订单号</th><th>订单人</th><th>下单时间</th><th>总价</th><th>状态</th><th>操作</th></tr>
      <c:forEach var="order" items="${orders}">
        <tr><td>${order.id}</td><td>${order.user.username}</td><td>${order.ordertime}</td>
        <td>¥${order.price}</td>
        <td><c:choose><c:when test="${order.state==true}"><span class="tag tag-ok">已发货</span></c:when><c:otherwise><span class="tag">未发货</span></c:otherwise></c:choose></td>
        <td><a href="${pageContext.request.contextPath}/client/ClientOrderDetailServlet?orderid=${order.id}">查看明细</a></td></tr>
      </c:forEach>
    </table></div>
    <c:if test="${empty orders}"><div class="empty"><div class="big">🧾</div>暂时没有订单。</div></c:if></div></main>
<jsp:include page="/client/_foot.jsp"/>
</body>
</html>
