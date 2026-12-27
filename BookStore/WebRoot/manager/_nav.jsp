<%@ page language="java" pageEncoding="UTF-8"%>
<%@ taglib uri="http://java.sun.com/jsp/jstl/core" prefix="c"%>
<aside class="admin-side">
  <h3>后台管理</h3><p>分类 · 图书 · 订单</p>
  <div class="group">分类管理</div>
  <a href="${pageContext.request.contextPath}/manager/addcategory.jsp">添加分类</a>
  <a href="${pageContext.request.contextPath}/manager/CategoryServlet?method=listall">查看分类</a>
  <div class="group">图书管理</div>
  <a href="${pageContext.request.contextPath}/manager/BookServlet?method=addUI">添加图书</a>
  <a href="${pageContext.request.contextPath}/manager/BookServlet?method=list">查看图书</a>
  <div class="group">订单管理</div>
  <a href="${pageContext.request.contextPath}/manager/ListOrderServlet?state=false">未发货订单</a>
  <a href="${pageContext.request.contextPath}/manager/ListOrderServlet?state=true">已发货订单</a>
  <div class="group">前台</div>
  <a href="${pageContext.request.contextPath}/client/IndexServlet?method=getAll">返回书店首页</a>
</aside>
