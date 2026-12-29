// 首屏主题初始化（防闪烁）：原为 index.html 内联脚本，因 CSP script-src 'self'
// 不放行内联脚本而外置为同源文件；index.html 在 head 中以普通 script 同步引用，
// 仍在首屏渲染前执行，行为不变。
try {
  var saved = localStorage.getItem('bookstore_theme');
  var dark = saved ? saved === 'dark' : window.matchMedia('(prefers-color-scheme: dark)').matches;
  if (dark) document.documentElement.classList.add('dark');
} catch (e) {}
