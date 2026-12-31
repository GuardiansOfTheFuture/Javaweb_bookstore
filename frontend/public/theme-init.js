// 首屏主题初始化（防闪烁）：原为 index.html 内联脚本，因 CSP script-src 'self'
// 不放行内联脚本而外置为同源文件；index.html 在 head 中以普通 script 同步引用，
// 仍在首屏渲染前执行，行为不变。
// 默认深色沉浸（浩哥 2026-12-31 选定 D 深色沉浸书房风 + F3 蓝黑商品网格）：
// 无保存偏好时直接深色；用户手动切浅色（saved==='light'）后尊重其选择。
try {
  var saved = localStorage.getItem('bookstore_theme');
  if (saved !== 'light') document.documentElement.classList.add('dark');
} catch (e) {
  document.documentElement.classList.add('dark');
}
