<%@ page language="java" pageEncoding="UTF-8"%>
<%@ taglib uri="http://java.sun.com/jsp/jstl/core" prefix="c"%>
<header class="topbar"><div class="wrap topbar-in">
  <a class="logo" href="${pageContext.request.contextPath}/client/IndexServlet?method=getAll"><span class="logo-mark">书</span>网上书店</a>
  <nav class="nav">
    <a href="${pageContext.request.contextPath}/client/IndexServlet?method=getAll">首页</a>
    <a href="${pageContext.request.contextPath}/client/listcart.jsp">购物车</a>
    <a href="${pageContext.request.contextPath}/client/ClientListOrderServlet?userid=${user.id}">我的订单</a>
    <a href="${pageContext.request.contextPath}/manager.jsp">后台管理</a>
  </nav>
  <div class="top-actions">
    <c:if test="${user==null}">
      <form class="login-form" action="${pageContext.request.contextPath}/client/LoginServlet" method="post">
        <input class="input input-sm" type="text" name="username" placeholder="用户名" required>
        <input class="input input-sm" type="password" name="password" placeholder="密码" required>
        <button class="btn btn-primary btn-sm" type="submit">登录</button>
        <a class="btn btn-sm" href="${pageContext.request.contextPath}/client/register.jsp">注册</a>
      </form>
    </c:if>
    <c:if test="${user!=null}">
      <span class="welcome">欢迎您，${user.username}</span>
      <a class="btn btn-sm" href="${pageContext.request.contextPath}/client/LoginOutServlet">注销</a>
    </c:if>
  </div>
</div></header>
