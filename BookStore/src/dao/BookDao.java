package dao;

import java.util.List;

import domain.Book;

public interface BookDao {

	void add(Book book);

	Book find(String id);
	
	public List<Book> getPageData(int startindex, int pagesize);
	
	public int getTotalRecord();

	public List<Book> getPageData(int startindex, int pagesize, String category_id);
	
	public int getTotalRecord(String category_id);

	/**
	 * Knowledge-base search: books whose name, author or description
	 * contains the keyword (substring match). Used by
	 * ai.KnowledgeSearchService as the retrieval layer for the AI
	 * assistant; ranking is done in the service, not in SQL.
	 */
	public List<Book> searchByKeyword(String keyword, int limit);

}