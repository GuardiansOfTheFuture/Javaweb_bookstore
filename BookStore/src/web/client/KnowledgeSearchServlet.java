package web.client;

import java.io.IOException;
import java.io.PrintWriter;

import javax.servlet.ServletException;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

import ai.KbJson;
import ai.KbSearchResult;
import ai.KnowledgeSearchService;
import dao.BookDao;
import utils.DaoFactory;

/**
 * Knowledge-base search API (AI chat + knowledge base, step 1).
 *
 *   GET /client/KnowledgeSearchServlet?q=\u5173\u952e\u8bcd&limit=5
 *
 * Returns JSON: {query, message, books:[{id,name,author,price,
 * stock,description,score}], faqs:[{question,answer,score}]}.
 * stock is null while the book table has no stock column.
 * Bad input -> HTTP 400 {"error":"\u4eba\u8bdd\u63d0\u793a"}; unexpected failure ->
 * HTTP 500 with a generic message (internals are logged server-side
 * only, never leaked to the client).
 *
 * Step 2 (chat API) will reuse KnowledgeSearchService directly and
 * read the model API key from the ALI-KEY environment variable (legacy
 * BOOKSTORE_AI_API_KEY is also accepted); this endpoint needs no key.
 */
public class KnowledgeSearchServlet extends HttpServlet {

    private KnowledgeSearchService searchService;

    public void init() throws ServletException {
        BookDao bookDao = DaoFactory.getInstance()
            .createDao("dao.impl.BookDaoImpl", BookDao.class);
        searchService = new KnowledgeSearchService(bookDao);
    }

    public void doGet(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        response.setContentType("application/json;charset=UTF-8");
        PrintWriter out = response.getWriter();
        try {
            String query = request.getParameter("q");
            int limit = parseLimit(request.getParameter("limit"));
            KbSearchResult result = searchService.search(query, limit);
            out.write(KbJson.toJson(result));
        } catch (IllegalArgumentException e) {
            response.setStatus(HttpServletResponse.SC_BAD_REQUEST);
            out.write(KbJson.errorJson(e.getMessage()));
        } catch (Exception e) {
            e.printStackTrace();
            response.setStatus(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
            out.write(KbJson.errorJson("\u77e5\u8bc6\u5e93\u68c0\u7d22\u6682\u65f6\u4e0d\u53ef\u7528\uff0c\u8bf7\u7a0d\u540e\u518d\u8bd5\u3002"));
        }
    }

    private int parseLimit(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return KnowledgeSearchService.DEFAULT_LIMIT;
        }
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("limit \u53c2\u6570\u5fc5\u987b\u662f\u6570\u5b57\u3002");
        }
    }
}
