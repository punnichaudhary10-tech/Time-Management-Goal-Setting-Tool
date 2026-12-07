
package admin;

import database.DBConnection;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Timestamp;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class AdminService {

        // =========================================
        // 1. CREATE GOAL PARAMETER
        // =========================================
        public void createGoalParameter(GoalParameter parameter) {

                String sql = "INSERT INTO goal_parameters "
                                + "(goal_type, tracking_metric, target_unit, created_by) "
                                + "VALUES (?, ?, ?, ?)";

                try (
                                Connection connection = DBConnection.getConnection();
                                PreparedStatement statement = connection.prepareStatement(sql)) {

                        statement.setString(1, parameter.getGoalType());
                        statement.setString(2, parameter.getTrackingMetric());
                        statement.setString(3, parameter.getTargetUnit());

                        if (parameter.getCreatedBy() != null) {
                                statement.setInt(4, parameter.getCreatedBy());
                        } else {
                                statement.setNull(4, java.sql.Types.INTEGER);
                        }

                        statement.executeUpdate();

                        System.out.println("Goal parameter created successfully!");

                } catch (Exception e) {
                        System.out.println("Unable to create goal parameter!");
                        e.printStackTrace();
                }
        }

        // =========================================
        // 2. GET ALL GOAL PARAMETERS
        // =========================================
        public List<GoalParameter> getAllGoalParameters() {

                List<GoalParameter> parameters = new ArrayList<>();

                String sql = "SELECT * FROM goal_parameters";

                try (
                                Connection connection = DBConnection.getConnection();
                                PreparedStatement statement = connection.prepareStatement(sql);
                                ResultSet result = statement.executeQuery()) {

                        while (result.next()) {

                                Integer createdBy = result.getObject("created_by") == null
                                                ? null
                                                : result.getInt("created_by");

                                Timestamp createdAt = result.getTimestamp("created_at");

                                parameters.add(
                                                new GoalParameter(
                                                                result.getInt("parameter_id"),
                                                                result.getString("goal_type"),
                                                                result.getString("tracking_metric"),
                                                                result.getString("target_unit"),
                                                                createdBy,
                                                                createdAt.toLocalDateTime()));
                        }

                } catch (Exception e) {
                        System.out.println("Unable to fetch goal parameters!");
                        e.printStackTrace();
                }

                return parameters;
        }

        // =========================================
        // 3. UPDATE GOAL PARAMETER
        // =========================================
        public void updateGoalParameter(
                        int parameterId,
                        String goalType,
                        String trackingMetric,
                        String targetUnit) {

                String sql = "UPDATE goal_parameters SET "
                                + "goal_type = ?, "
                                + "tracking_metric = ?, "
                                + "target_unit = ? "
                                + "WHERE parameter_id = ?";

                try (
                                Connection connection = DBConnection.getConnection();
                                PreparedStatement statement = connection.prepareStatement(sql)) {

                        statement.setString(1, goalType);
                        statement.setString(2, trackingMetric);
                        statement.setString(3, targetUnit);
                        statement.setInt(4, parameterId);

                        int rows = statement.executeUpdate();

                        if (rows > 0) {
                                System.out.println("Goal parameter updated successfully!");
                        } else {
                                System.out.println("Goal parameter not found!");
                        }

                } catch (Exception e) {
                        System.out.println("Unable to update goal parameter!");
                        e.printStackTrace();
                }
        }

        // =========================================
        // 4. DELETE GOAL PARAMETER
        // =========================================
        public void deleteGoalParameter(int parameterId) {

                String sql = "DELETE FROM goal_parameters WHERE parameter_id = ?";

                try (
                                Connection connection = DBConnection.getConnection();
                                PreparedStatement statement = connection.prepareStatement(sql)) {

                        statement.setInt(1, parameterId);

                        int rows = statement.executeUpdate();

                        if (rows > 0) {
                                System.out.println("Goal parameter deleted successfully!");
                        } else {
                                System.out.println("Goal parameter not found!");
                        }

                } catch (Exception e) {
                        System.out.println("Unable to delete goal parameter!");
                        e.printStackTrace();
                }
        }

        // =========================================
        // 5. GET ALL USERS
        // =========================================
        public List<Map<String, Object>> getAllUsers() {

                List<Map<String, Object>> users = new ArrayList<>();

                String sql = "SELECT user_id, name, email, role, created_at "
                                + "FROM users ORDER BY user_id";

                try (
                                Connection connection = DBConnection.getConnection();
                                PreparedStatement statement = connection.prepareStatement(sql);
                                ResultSet result = statement.executeQuery()) {

                        while (result.next()) {

                                Map<String, Object> user = new LinkedHashMap<>();

                                user.put("userId", result.getInt("user_id"));
                                user.put("name", result.getString("name"));
                                user.put("email", result.getString("email"));
                                user.put("role", result.getString("role"));
                                user.put("createdAt", result.getTimestamp("created_at") == null
                                                ? null
                                                : result.getTimestamp("created_at").toString());

                                users.add(user);
                        }

                } catch (Exception e) {
                        System.out.println("Unable to fetch users!");
                        e.printStackTrace();
                }

                return users;
        }

        // =========================================
        // 6. VIEW ALL USERS IN CONSOLE
        // =========================================
        public void viewAllUsers() {

                List<Map<String, Object>> users = getAllUsers();

                System.out.println("\n----- ALL USERS -----");

                for (Map<String, Object> user : users) {

                        System.out.println("User ID: " + user.get("userId"));
                        System.out.println("Name: " + user.get("name"));
                        System.out.println("Email: " + user.get("email"));
                        System.out.println("Role: " + user.get("role"));
                        System.out.println("Created At: " + user.get("createdAt"));
                        System.out.println("---------------------");
                }
        }

        // =========================================
        // 7. DELETE USER
        // =========================================
        public void deleteUser(int userId) {

                String sql = "DELETE FROM users WHERE user_id = ?";

                try (
                                Connection connection = DBConnection.getConnection();
                                PreparedStatement statement = connection.prepareStatement(sql)) {

                        statement.setInt(1, userId);

                        int rows = statement.executeUpdate();

                        if (rows > 0) {
                                System.out.println("User deleted successfully!");
                        } else {
                                System.out.println("User not found!");
                        }

                } catch (Exception e) {
                        System.out.println("Unable to delete user!");
                        e.printStackTrace();
                }
        }

        // =========================================
        // 8. ADD USAGE LOG
        // =========================================
        public void addUsageLog(int userId, String activity) {

                String sql = "INSERT INTO usage_logs (user_id, activity) VALUES (?, ?)";

                try (
                                Connection connection = DBConnection.getConnection();
                                PreparedStatement statement = connection.prepareStatement(sql)) {

                        statement.setInt(1, userId);
                        statement.setString(2, activity);

                        statement.executeUpdate();

                        System.out.println("Activity logged successfully!");

                } catch (Exception e) {
                        System.out.println("Unable to log activity!");
                        e.printStackTrace();
                }
        }

        // =========================================
        // 9. GET ALL USAGE LOGS
        // =========================================
        public List<Map<String, Object>> getAllUsageLogs() {

                List<Map<String, Object>> logs = new ArrayList<>();

                String sql = "SELECT l.log_id, l.user_id, "
                                + "u.name, l.activity, l.activity_time "
                                + "FROM usage_logs l "
                                + "JOIN users u ON l.user_id = u.user_id "
                                + "ORDER BY l.activity_time DESC";

                try (
                                Connection connection = DBConnection.getConnection();
                                PreparedStatement statement = connection.prepareStatement(sql);
                                ResultSet result = statement.executeQuery()) {

                        while (result.next()) {

                                Map<String, Object> log = new LinkedHashMap<>();

                                log.put("logId", result.getInt("log_id"));
                                log.put("userId", result.getInt("user_id"));
                                log.put("name", result.getString("name"));
                                log.put("activity", result.getString("activity"));

                                Timestamp activityTime = result.getTimestamp("activity_time");

                                log.put("activityTime",
                                                activityTime == null ? null : activityTime.toString());

                                logs.add(log);
                        }

                } catch (Exception e) {
                        System.out.println("Unable to fetch usage logs!");
                        e.printStackTrace();
                }

                return logs;
        }

        // =========================================
        // 10. VIEW USAGE LOGS IN CONSOLE
        // =========================================
        public void viewUsageLogs() {

                List<Map<String, Object>> logs = getAllUsageLogs();

                System.out.println("\n----- USAGE LOGS -----");

                for (Map<String, Object> log : logs) {

                        System.out.println("Log ID: " + log.get("logId"));
                        System.out.println("User ID: " + log.get("userId"));
                        System.out.println("User: " + log.get("name"));
                        System.out.println("Activity: " + log.get("activity"));
                        System.out.println("Time: " + log.get("activityTime"));
                        System.out.println("----------------------");
                }
        }
}
