package dao;

import domain.User;

public interface UserDao {

	void add(User user);

	User find(String id);

	User findByUsername(String username);

	void updatePassword(String id, String hashedPassword);

}