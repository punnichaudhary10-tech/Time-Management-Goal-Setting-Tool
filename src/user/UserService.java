package user;

import database.DBConnection;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.Base64;

public class UserService {

    private static final int SALT_LENGTH = 16;
    private static final int HASH_LENGTH = 32;
    private static final int ITERATIONS = 600_000;

    public boolean registerUser(User user) {

        String sql = "INSERT INTO users (name, email, password, role) " +
                "VALUES (?, ?, ?, ?)";

        Connection connection = null;

        try {

            connection = DBConnection.getConnection();

            if (connection == null) {
                System.out.println("Database connection failed.");
                return false;
            }

            String hashedPassword = hashPassword(user.getPassword());

            try (PreparedStatement statement = connection.prepareStatement(sql)) {

                statement.setString(1, user.getUsername());
                statement.setString(2, user.getEmail().trim());
                statement.setString(3, hashedPassword);
                statement.setString(4, "USER");

                statement.executeUpdate();

                System.out.println("User Registered Successfully");

                return true;
            }

        } catch (Exception e) {

            System.out.println("Registration Failed");
            e.printStackTrace();

            return false;

        } finally {

            if (connection != null) {

                try {
                    connection.close();
                } catch (Exception e) {
                    e.printStackTrace();
                }
            }
        }
    }

    public boolean loginUser(
            String email,
            String password) {

        String sql = "SELECT user_id, name, email, role, password " +
                "FROM users " +
                "WHERE email = ? " +
                "LIMIT 1";

        Connection connection = null;

        try {

            connection = DBConnection.getConnection();

            if (connection == null) {
                System.out.println("Database connection failed.");
                return false;
            }

            try (PreparedStatement statement = connection.prepareStatement(sql)) {

                statement.setString(1, email.trim());

                try (ResultSet result = statement.executeQuery()) {

                    if (!result.next()) {

                        System.out.println("Invalid Email or Password");
                        return false;
                    }

                    String storedPassword = result.getString("password");

                    boolean passwordValid;

                    /*
                     * New accounts use PBKDF2 hashes.
                     */
                    if (isHashedPassword(storedPassword)) {

                        passwordValid = verifyPassword(
                                password,
                                storedPassword);

                    } else {

                        /*
                         * Backward compatibility for old accounts
                         * that were created before password hashing
                         * was implemented.
                         */
                        passwordValid = MessageDigest.isEqual(
                                password.getBytes(StandardCharsets.UTF_8),
                                storedPassword.getBytes(StandardCharsets.UTF_8));

                        /*
                         * If the old plaintext password is correct,
                         * immediately replace it with a secure hash.
                         */
                        if (passwordValid) {

                            String newHash = hashPassword(password);

                            updatePasswordHash(
                                    connection,
                                    result.getInt("user_id"),
                                    newHash);
                        }
                    }

                    if (!passwordValid) {

                        System.out.println(
                                "Invalid Email or Password");

                        return false;
                    }

                    System.out.println("Login Successful");

                    System.out.println(
                            "User ID: " +
                                    result.getInt("user_id"));

                    System.out.println(
                            "Name: " +
                                    result.getString("name"));

                    System.out.println(
                            "Role: " +
                                    result.getString("role"));

                    return true;
                }
            }

        } catch (Exception e) {

            System.out.println("Login Failed");
            e.printStackTrace();

            return false;

        } finally {

            if (connection != null) {

                try {
                    connection.close();
                } catch (Exception e) {
                    e.printStackTrace();
                }
            }
        }
    }

    private String hashPassword(String password)
            throws Exception {

        byte[] salt = new byte[SALT_LENGTH];

        SecureRandom secureRandom = new SecureRandom();
        secureRandom.nextBytes(salt);

        PBEKeySpec spec = new PBEKeySpec(
                password.toCharArray(),
                salt,
                ITERATIONS,
                HASH_LENGTH * 8);

        SecretKeyFactory factory = SecretKeyFactory.getInstance(
                "PBKDF2WithHmacSHA256");

        byte[] hash = factory.generateSecret(spec).getEncoded();

        spec.clearPassword();

        return "PBKDF2$" +
                ITERATIONS +
                "$" +
                Base64.getEncoder().encodeToString(salt) +
                "$" +
                Base64.getEncoder().encodeToString(hash);
    }

    private boolean verifyPassword(
            String password,
            String storedHash)
            throws Exception {

        String[] parts = storedHash.split("\\$");

        if (parts.length != 4) {
            return false;
        }

        int iterations = Integer.parseInt(parts[1]);

        byte[] salt = Base64.getDecoder().decode(parts[2]);

        byte[] expectedHash = Base64.getDecoder().decode(parts[3]);

        PBEKeySpec spec = new PBEKeySpec(
                password.toCharArray(),
                salt,
                iterations,
                expectedHash.length * 8);

        SecretKeyFactory factory = SecretKeyFactory.getInstance(
                "PBKDF2WithHmacSHA256");

        byte[] actualHash = factory.generateSecret(spec).getEncoded();

        spec.clearPassword();

        return MessageDigest.isEqual(
                expectedHash,
                actualHash);
    }

    private boolean isHashedPassword(
            String password) {

        return password != null &&
                password.startsWith("PBKDF2$");
    }

    private void updatePasswordHash(
            Connection connection,
            int userId,
            String hashedPassword)
            throws Exception {

        String sql = "UPDATE users SET password = ? " +
                "WHERE user_id = ?";

        try (PreparedStatement statement = connection.prepareStatement(sql)) {

            statement.setString(1, hashedPassword);
            statement.setInt(2, userId);

            statement.executeUpdate();
        }
    }

    public int getUserIdByEmail(String email) {

        String sql = "SELECT user_id " +
                "FROM users " +
                "WHERE email = ? " +
                "LIMIT 1";

        try (Connection connection = DBConnection.getConnection()) {

            if (connection == null) {
                return -1;
            }

            try (PreparedStatement statement = connection.prepareStatement(sql)) {

                statement.setString(
                        1,
                        email.trim());

                try (ResultSet result = statement.executeQuery()) {

                    if (result.next()) {

                        return result.getInt(
                                "user_id");
                    }
                }
            }

        } catch (Exception e) {

            System.err.println(
                    "User ID lookup failed: " +
                            e.getMessage());
        }

        return -1;
    }

    public boolean emailExists(String email) {

        String sql = "SELECT 1 " +
                "FROM users " +
                "WHERE email = ? " +
                "LIMIT 1";

        try (Connection connection = DBConnection.getConnection()) {

            if (connection == null) {
                return false;
            }

            try (PreparedStatement statement = connection.prepareStatement(sql)) {

                statement.setString(
                        1,
                        email.trim());

                try (ResultSet result = statement.executeQuery()) {

                    return result.next();
                }
            }

        } catch (Exception e) {

            System.err.println(
                    "Email check failed: " +
                            e.getMessage());

            return false;
        }
    }

    public UserProfile getUserProfileByEmail(
            String email) {

        String sql = "SELECT user_id, name, email, role, created_at " +
                "FROM users " +
                "WHERE email = ? " +
                "LIMIT 1";

        try (Connection connection = DBConnection.getConnection()) {

            if (connection == null) {
                return null;
            }

            try (PreparedStatement statement = connection.prepareStatement(sql)) {

                statement.setString(
                        1,
                        email.trim());

                try (ResultSet result = statement.executeQuery()) {

                    if (result.next()) {

                        return new UserProfile(

                                result.getInt("user_id"),

                                result.getString("name"),

                                result.getString("email"),

                                result.getString("role"),

                                result.getTimestamp(
                                        "created_at").toString());
                    }
                }
            }

        } catch (Exception e) {

            System.err.println(
                    "User profile lookup failed: " +
                            e.getMessage());
        }

        return null;
    }
}