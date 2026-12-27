<%@ page language="java" pageEncoding="UTF-8"%>
<%@ taglib uri="http://java.sun.com/jsp/jstl/core" prefix="c"%>
<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>提示 · 网上书店</title>
<link rel="stylesheet" href="${pageContext.request.contextPath}/assets/css/bookstore.css">
</head>
<body>
<jsp:include page="/client/_nav.jsp"/>
<main class="wrap"><div class="card msg"><div class="big">💡</div>
  <p style="font-size:17px">${message}</p>
  <p><a class="btn btn-primary" href="${pageContext.request.contextPath}/client/IndexServlet?method=getAll">返回首页</a></p>
</div></main>
<jsp:include page="/client/_foot.jsp"/>
</body>
</html>
