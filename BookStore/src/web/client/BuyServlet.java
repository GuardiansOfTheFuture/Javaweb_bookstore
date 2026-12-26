package web.client;

import java.io.IOException;

import javax.servlet.ServletException;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

import domain.Book;
import domain.Cart;
import service.impl.BusinessServiceImpl;

public class BuyServlet extends HttpServlet {

	public void doGet(HttpServletRequest request, HttpServletResponse response)
			throws ServletException, IOException {
		try{
			String bookid = request.getParameter("bookid");
			if(bookid == null || bookid.trim().isEmpty()){
				request.setAttribute("message", "没有指定要购买的图书，请从图书列表重新选择");
				request.getRequestDispatcher("/message.jsp").forward(request, response);
				return;
			}
			BusinessServiceImpl service = new BusinessServiceImpl();
			Book book = service.findBook(bookid);
			if(book == null){
				request.setAttribute("message", "这本书不存在或已下架，请换一本试试");
				request.getRequestDispatcher("/message.jsp").forward(request, response);
				return;
			}
			Cart cart = (Cart) request.getSession().getAttribute("cart");
			if(cart == null){
				cart = new Cart();
				request.getSession().setAttribute("cart", cart);
			}
			service.buyBook(cart, book);
			request.getRequestDispatcher("/client/listcart.jsp").forward(request, response);
		}catch(Exception e){
			e.printStackTrace();
			request.setAttribute("message", "购买失败");
			request.getRequestDispatcher("/message.jsp").forward(request, response);
		}
	}

	public void doPost(HttpServletRequest request, HttpServletResponse response)
			throws ServletException, IOException {

		doGet(request, response);
	}

}
