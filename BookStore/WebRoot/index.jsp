<%@ page language="java" pageEncoding="UTF-8"%>
<%@ taglib uri="http://java.sun.com/jsp/jstl/core" prefix="c"%>
<% response.sendRedirect(request.getContextPath() + "/client/IndexServlet?method=getAll"); %>
