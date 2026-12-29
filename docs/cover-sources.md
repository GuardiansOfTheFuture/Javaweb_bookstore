# 演示图书封面来源（provenance）

12 本演示书封面为中文版图书封面图，2026-12-29 通过图片搜索 API（Stefi image-search）与 Keenable 搜索核对书名/作者后下载入仓，裁切补边为 3:4 竖版，不盗链、不热链。文件同时存于 `BookStore/WebRoot/images/` 与 `backend/src/main/resources/covers/`（classpath 打包，部署不依赖启动目录）。封面版权归原出版社/作者所有，仅作演示书目展示。

| 文件 | 书名 | 图片来源 media_url | 来源页 page_url |
|---|---|---|---|
| demo-book-01.jpg | 深入理解计算机系统 | https://img.alicdn.com/i3/756849246/O1CN01gQGIQj2IAioyWiCM7-756849246.png | https://www.taouq.com/id-2KjRavNiotge6O7nMZIaK7tDtD-JRMPPdFaK47wV2aSV/ |
| demo-book-02.jpg | 人工智能：一种现代方法 | https://www.hainan-biuh.edu.cn/wp-content/uploads/2025/02/035081-01-2-768x0-c-default.webp | https://www.hainan-biuh.edu.cn/en/2025/02/13/four-biuh-students-listed-top-10-reading-champions-in-lian/ |
| demo-book-03.jpg | 算法导论 | https://ask.qcloudimg.com/http-save/yehe-2802732/t0ryrcrqoq.jpeg | https://cloud.tencent.com/developer/article/1369108 |
| demo-book-04.jpg | 数据密集型应用系统设计 | https://gcs.rimg.com.tw/g1/7/e1/cf/22121751638479_757.jpg | https://www.ruten.com.tw/item/22121751638479/ |
| demo-book-05.jpg | 人类简史 | https://geekdaxue.co/uploads/projects/weis@read/5c636334a5e44da3c79a1ae4d44c3d11.jpeg | https://geekdaxue.co/read/weis@read/lz0vfv |
| demo-book-06.jpg | 三体 | https://ihub.pub/wp-content/uploads/2023/09/e847933df8dcd10044121d72658b4710b8122f5c.jpg | https://cdn.ihub.pub/ |
| demo-book-07.jpg | 小王子 | https://www.chinaccer.com/upload/3FjAjFk4k5PVZ3CHKHFaGEg%3DLjWpbGusRBzoZL0Zc3iwAIF5MG96MkTkc3v3f1g8f7w8opuor7D2r4tzEuEpmDxTgGw9TJxFcpQAOIEl-09uKyHtRGxsfDz4YIEZX | https://www.chinaccer.com/1441733a |
| demo-book-08.jpg | 原子习惯 | https://images.vocus.cc/b4291b16-c03e-40aa-a602-dd630a2abba9.jpg | https://vocus.cc:443/article/64d88d16fd897800019da5ba |
| demo-book-09.jpg | 被讨厌的勇气 | https://img3.winxuancdn.com/9619/1202209619_49_3_original_800x800.jpg?27043000 | https://www.winxuan.com/front/ranklist/category/30000 |
| demo-book-10.jpg | 穷查理宝典 | http://wulolife.com/cdn/shop/products/s28875892.jpg?v=1658485290 | https://wulolife.com/en/products/%E7%A9%B7%E6%9F%A5%E7%90%86%E5%AE%9D%E5%85%B8-%E4%BD%9C%E8%80%85-%E5%BD%BC%E5%BE%97-%E8%80%83%E5%A4%AB%E6%9B%BC-%E5%89%AF%E6%A0%87%E9%A2%98-%E6%9F%A5%E7%90%86-%E8%8A%92%E6%A0%BC%E6%99%BA%E6%85%A7%E7%AE%B4%E8%A8%80%E5%BD%95 |
| demo-book-11.jpg | 从0到1 | https://img.alicdn.com/i1/1087680236/O1CN011Dc7vAqzuwvzafH_!!1087680236.jpg | （图片搜索未返回来源页） |
| demo-book-12.jpg | 代码整洁之道 | https://developer.qcloudimg.com/http-save/yehe-1327231/685fb5d21fbf368bf17a69b1fe106d8f.jpg | https://cloud.tencent.com/developer/article/2244746 |

说明：04《数据密集型应用系统设计》与 08《原子习惯》搜到的清晰对版图为繁体中文版封面（資料密集型應用系統設計 / 原子習慣），书名作者一致；其余为简体中文版。12 已避开同名《代码整洁之道：程序员的职业素养》(The Clean Coder)，用 Clean Code 正版封面。
