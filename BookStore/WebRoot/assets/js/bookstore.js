// AI 荐书助手聊天窗（2026-12-27）：当前接知识库检索接口 KnowledgeSearchServlet，
// 大模型对话接口（第②步）上线后改 fetch 目标即可，UI 契约不变。
(function () {
  var fab = document.getElementById('chatFab');
  var panel = document.getElementById('chatPanel');
  var body = document.getElementById('chatBody');
  var input = document.getElementById('chatInput');
  var send = document.getElementById('chatSend');
  if (!fab || !panel) return;
  var ctx = fab.getAttribute('data-context') || '';

  function bubble(cls, text) {
    var d = document.createElement('div');
    d.className = 'bubble ' + cls;
    d.textContent = text;
    body.appendChild(d);
    body.scrollTop = body.scrollHeight;
    return d;
  }
  function greet() {
    if (body.childElementCount) return;
    bubble('ai', '你好，我是书店的 AI 荐书助手 📚\n告诉我想看的书名、作者或主题，我先查书店知识库再回答；查不到的我不会瞎编。');
  }
  fab.addEventListener('click', function () {
    panel.classList.toggle('open');
    if (panel.classList.contains('open')) { greet(); input.focus(); }
  });

  function ask() {
    var q = input.value.trim();
    if (!q) return;
    bubble('me', q);
    input.value = '';
    var wait = bubble('ai', '正在查知识库…');
    fetch(ctx + '/client/KnowledgeSearchServlet?q=' + encodeURIComponent(q) + '&limit=5')
      .then(function (r) { return r.json(); })
      .then(function (data) {
        wait.textContent = '';
        var head = document.createElement('div');
        head.textContent = data.message || '查到了这些：';
        wait.appendChild(head);
        (data.books || []).forEach(function (b) {
          var d = document.createElement('div');
          d.className = 'kb-book';
          d.textContent = '《' + b.name + '》' + b.author + ' · ¥' + b.price +
            (b.stock === null || b.stock === undefined ? ' · 库存未知' : ' · 库存 ' + b.stock) +
            (b.description ? '\n' + b.description : '');
          wait.appendChild(d);
        });
        (data.faqs || []).forEach(function (f) {
          var d = document.createElement('div');
          d.className = 'kb-book';
          d.textContent = f.question + '\n' + f.answer;
          wait.appendChild(d);
        });
        body.scrollTop = body.scrollHeight;
      })
      .catch(function () {
        wait.textContent = '抱歉，知识库暂时联系不上，请稍后再试，或先逛逛书目列表。';
      });
  }
  send.addEventListener('click', ask);
  input.addEventListener('keydown', function (e) { if (e.key === 'Enter') ask(); });
})();
