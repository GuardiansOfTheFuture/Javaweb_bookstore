<%@ page language="java" pageEncoding="UTF-8"%>
<%@ taglib uri="http://java.sun.com/jsp/jstl/core" prefix="c"%>
<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>后台 · 订单明细 · 网上书店</title>
<link rel="stylesheet" href="${pageContext.request.contextPath}/assets/css/bookstore.css">
</head>
<body>
<jsp:include page="/client/_nav.jsp"/>
<main class="wrap"><div class="admin"><jsp:include page="/manager/_nav.jsp"/>
<section class="card" style="margin:0"><h2>订单明细</h2><div class="table-wrap"><table class="data">
      <tr><th>书名</th><th>售价</th><th>数量</th><th>小计</th></tr>
      <c:forEach var="orderitem" items="${order.orderitems}">
        <tr><td>${orderitem.book.name}</td><td>¥${orderitem.book.price}</td>
        <td>${orderitem.quantity}</td><td>¥${orderitem.price}</td></tr>
      </c:forEach>
    </table></div>
    <div class="total-row"><span class="total">订单总价 <b>¥${order.price}</b></span></div>
    <h3 style="margin-top:28px">收货人信息</h3>
    <div class="table-wrap"><table class="data">
      <tr><th>用户</th><th>电话</th><th>手机</th><th>地址</th><th>邮箱</th></tr>
      <tr><td>${order.user.username}</td><td>${order.user.phone}</td><td>${order.user.cellphone}</td>
      <td>${order.user.address}</td><td>${order.user.email}</td></tr>
    </table></div></section></div></main>
<jsp:include page="/client/_foot.jsp"/>
</body>
</html>
