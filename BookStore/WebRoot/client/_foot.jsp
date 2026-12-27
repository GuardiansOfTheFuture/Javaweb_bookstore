<%@ page language="java" pageEncoding="UTF-8"%>
<%@ taglib uri="http://java.sun.com/jsp/jstl/core" prefix="c"%>
<footer class="footer"><div class="wrap">网上书店 · Javaweb_bookstore（演示数据为 demo 假数据）· AI 荐书助手先查知识库再回答</div></footer>
<button class="chat-fab" id="chatFab" data-context="${pageContext.request.contextPath}">💬 AI 荐书助手</button>
<section class="chat-panel" id="chatPanel" aria-label="AI 荐书助手">
  <div class="chat-head"><b>AI 荐书助手</b><div>先查书店知识库再回答 · 查不到不瞎编</div></div>
  <div class="chat-body" id="chatBody"></div>
  <div class="chat-foot">
    <input class="input" id="chatInput" type="text" placeholder="想看什么书？试试输入书名或作者" maxlength="100">
    <button class="btn btn-primary" id="chatSend" type="button">发送</button>
  </div>
</section>
<script src="${pageContext.request.contextPath}/assets/js/bookstore.js"></script>
