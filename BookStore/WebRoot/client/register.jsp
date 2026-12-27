<%@ page language="java" pageEncoding="UTF-8"%>
<%@ taglib uri="http://java.sun.com/jsp/jstl/core" prefix="c"%>
<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>注册 · 网上书店</title>
<link rel="stylesheet" href="${pageContext.request.contextPath}/assets/css/bookstore.css">
</head>
<body>
<jsp:include page="/client/_nav.jsp"/>
<main class="wrap"><div class="card narrow">
  <h2>注册账号</h2><p style="color:var(--muted)">注册后即可下单、查看订单。演示环境请勿填写真实个人信息。</p>
  <form action="${pageContext.request.contextPath}/client/RegisterServlet" method="post">
      <label class="field"><span>用户名</span><input class="input" type="text" name="username" placeholder="起个好记的名字" required></label>
      <label class="field"><span>密码</span><input class="input" type="password" name="password" placeholder="至少 6 位" required></label>
      <label class="field"><span>电话</span><input class="input" type="text" name="phone" placeholder="" required></label>
      <label class="field"><span>手机</span><input class="input" type="text" name="cellphone" placeholder="" required></label>
      <label class="field"><span>邮箱</span><input class="input" type="email" name="email" placeholder="name@example.com" required></label>
      <label class="field"><span>住址</span><input class="input" type="text" name="address" placeholder="收货地址" required></label>
    <button class="btn btn-primary" type="submit" style="width:100%;justify-content:center">注册</button>
  </form>
</div></main>
<jsp:include page="/client/_foot.jsp"/>
</body>
</html>
