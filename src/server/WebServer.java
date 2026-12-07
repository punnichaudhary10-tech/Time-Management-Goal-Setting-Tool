package server;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import admin.AdminService;
import admin.GoalParameter;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import goal.Goal;
import goal.GoalService;
import progress.Progress;
import progress.ProgressService;
import timetracking.TimeEntry;
import timetracking.TimeTrackingService;
import user.User;
import user.UserProfile;
import user.UserService;

public class WebServer {

        /*
         * ================================
         * SESSION MANAGEMENT
         * ================================
         */

        private static final Map<String, Integer> SESSIONS = new ConcurrentHashMap<>();

        private static final Map<String, String> SESSION_ROLES = new ConcurrentHashMap<>();

        private static final SecureRandom SECURE_RANDOM = new SecureRandom();

        /*
         * ================================
         * FRONTEND PATH
         * ================================
         */

        private static final Path FRONTEND_PATH = Paths.get("frontend")
                        .toAbsolutePath()
                        .normalize();

        /*
         * ================================
         * CREATE SESSION
         * ================================
         */

        private static String createSession(int userId, String role) {

                byte[] bytes = new byte[32];
                SECURE_RANDOM.nextBytes(bytes);

                String token = Base64.getUrlEncoder()
                                .withoutPadding()
                                .encodeToString(bytes);

                SESSIONS.put(token, userId);
                SESSION_ROLES.put(token, role == null ? "USER" : role.toUpperCase());

                return token;
        }

        private static String getSessionToken(HttpExchange exchange) {

                String authorization = exchange.getRequestHeaders()
                                .getFirst("Authorization");

                if (authorization != null && authorization.startsWith("Bearer ")) {
                        String token = authorization.substring("Bearer ".length()).trim();
                        if (!token.isBlank()) {
                                return token;
                        }
                }

                String cookieHeader = exchange.getRequestHeaders().getFirst("Cookie");

                if (cookieHeader != null) {
                        for (String cookie : cookieHeader.split(";")) {
                                String[] parts = cookie.trim().split("=", 2);
                                if (parts.length == 2 && "TMGT_SESSION".equals(parts[0])) {
                                        return parts[1].trim();
                                }
                        }
                }

                return null;
        }

        private static Integer getAuthenticatedUserId(HttpExchange exchange) {

                String token = getSessionToken(exchange);
                return token == null ? null : SESSIONS.get(token);
        }

        private static String getAuthenticatedRole(HttpExchange exchange) {

                String token = getSessionToken(exchange);
                return token == null ? null : SESSION_ROLES.get(token);
        }

        private static boolean requireAuthentication(HttpExchange exchange)
                        throws IOException {

                if (getAuthenticatedUserId(exchange) != null) {
                        return true;
                }

                sendResponse(exchange, 401, "Authentication required");
                return false;
        }

        private static boolean requireAdmin(HttpExchange exchange)
                        throws IOException {

                if (!requireAuthentication(exchange)) {
                        return false;
                }

                if ("ADMIN".equalsIgnoreCase(getAuthenticatedRole(exchange))) {
                        return true;
                }

                sendResponse(exchange, 403, "Administrator access required");
                return false;
        }

        private static boolean ownsGoal(
                        HttpExchange exchange,
                        GoalService goalService,
                        int goalId) throws IOException {

                Integer userId = getAuthenticatedUserId(exchange);

                if (userId == null) {
                        sendResponse(exchange, 401, "Authentication required");
                        return false;
                }

                Goal goal = goalService.getGoalById(goalId);

                if (goal == null) {
                        sendResponse(exchange, 404, "Goal not found");
                        return false;
                }

                if (goal.getUserId() != userId) {
                        sendResponse(exchange, 403, "You are not authorized to access this goal");
                        return false;
                }

                return true;
        }

        private static void setSessionCookie(HttpExchange exchange, String token) {

                String forwardedProto = exchange.getRequestHeaders()
                                .getFirst("X-Forwarded-Proto");

                boolean secure = "https".equalsIgnoreCase(forwardedProto)
                                || "https".equalsIgnoreCase(exchange.getRequestHeaders()
                                                .getFirst("Origin") == null
                                                                ? ""
                                                                : exchange.getRequestHeaders().getFirst("Origin")
                                                                                .split(":", 2)[0]);

                String cookie = "TMGT_SESSION=" + token
                                + "; Path=/; HttpOnly; SameSite=Lax; Max-Age=3600"
                                + (secure ? "; Secure" : "");

                exchange.getResponseHeaders().add("Set-Cookie", cookie);
        }

        /*
         * ================================
         * MAIN
         * ================================
         */

        public static void main(String[] args)
                        throws IOException {

                int port = getPort();

                HttpServer server = HttpServer.create(
                                new InetSocketAddress("0.0.0.0", port),
                                0);

                UserService userService = new UserService();

                GoalService goalService = new GoalService();

                ProgressService progressService = new ProgressService();

                TimeTrackingService timeTrackingService = new TimeTrackingService();

                AdminService adminService = new AdminService();

                /*
                 * ================================
                 * SINGLE API ENTRY POINT
                 * ================================
                 */

                server.createContext(
                                "/api/",
                                exchange -> handleApi(
                                                exchange,
                                                userService,
                                                goalService,
                                                progressService,
                                                timeTrackingService,
                                                adminService));

                /*
                 * ================================
                 * SINGLE FRONTEND ENTRY POINT
                 * ================================
                 */

                server.createContext(
                                "/",
                                WebServer::serveFrontend);

                server.start();

                System.out.println("=================================");
                System.out.println("Web server started successfully!");
                System.out.println("Port: " + port);
                System.out.println("Frontend: /");
                System.out.println("API: /api/");
                System.out.println("=================================");
        }

        /*
         * ================================
         * API ROUTER
         * ================================
         */

        private static void handleApi(
                        HttpExchange exchange,
                        UserService userService,
                        GoalService goalService,
                        ProgressService progressService,
                        TimeTrackingService timeTrackingService,
                        AdminService adminService)
                        throws IOException {

                addCorsHeaders(exchange);

                if ("OPTIONS".equalsIgnoreCase(
                                exchange.getRequestMethod())) {

                        exchange.sendResponseHeaders(
                                        204,
                                        -1);

                        exchange.close();

                        return;
                }

                String path = exchange.getRequestURI().getPath();

                System.out.println(
                                "API request: "
                                                + exchange.getRequestMethod()
                                                + " "
                                                + path);

                /*
                 * LOGIN
                 */

                if (path.equals("/api/login")) {

                        handleLogin(
                                        exchange,
                                        userService);

                        return;
                }

                /*
                 * REGISTER
                 */

                if (path.equals("/api/register")) {

                        handleRegister(
                                        exchange,
                                        userService);

                        return;
                }

                /*
                 * USER ID
                 */

                if (path.equals("/api/user/id")) {

                        handleGetUserId(
                                        exchange,
                                        userService);

                        return;
                }

                /*
                 * USER PROFILE
                 */

                if (path.equals("/api/user/profile")) {

                        handleGetUserProfile(
                                        exchange,
                                        userService);

                        return;
                }

                /*
                 * GOALS
                 */

                if (path.equals("/api/goals")
                                || path.startsWith("/api/goals/")) {

                        handleGoals(
                                        exchange,
                                        goalService,
                                        userService);

                        return;
                }

                /*
                 * PROGRESS
                 */

                if (path.equals("/api/progress")
                                || path.startsWith("/api/progress/")) {

                        handleProgress(
                                        exchange,
                                        progressService,
                                        goalService);

                        return;
                }

                /*
                 * TIME TRACKING
                 */

                if (path.equals("/api/time-tracking")
                                || path.startsWith(
                                                "/api/time-tracking/")) {

                        handleTimeTracking(
                                        exchange,
                                        timeTrackingService,
                                        goalService);

                        return;
                }

                /*
                 * ADMIN
                 */

                if (path.equals("/api/admin")
                                || path.startsWith("/api/admin/")) {

                        handleAdmin(
                                        exchange,
                                        adminService);

                        return;
                }

                sendResponse(
                                exchange,
                                404,
                                "API route not found");
        }

        /*
         * ================================
         * LOGIN
         * POST /api/login
         * ================================
         */

        private static void handleLogin(
                        HttpExchange exchange,
                        UserService userService) throws IOException {

                if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                        sendResponse(exchange, 405, "Method Not Allowed");
                        return;
                }

                Map<String, String> formData = parseFormData(readBody(exchange));
                String email = formData.get("email");
                String password = formData.get("password");

                if (isBlank(email) || isBlank(password)) {
                        sendResponse(exchange, 400, "Email and Password are required");
                        return;
                }

                if (!userService.loginUser(email.trim(), password)) {
                        sendResponse(exchange, 401, "Invalid Email or Password");
                        return;
                }

                int userId = userService.getUserIdByEmail(email.trim());
                UserProfile profile = userService.getUserProfileByEmail(email.trim());

                if (userId <= 0 || profile == null) {
                        sendResponse(exchange, 500, "Unable to create session");
                        return;
                }

                String token = createSession(userId, profile.getRole());
                setSessionCookie(exchange, token);

                String json = "{"
                                + "\"message\":" + jsonString("Login Successful") + ","
                                + "\"token\":" + jsonString(token)
                                + "}";

                sendJson(exchange, 200, json);
        }

        /*
         * ================================
         * REGISTER
         * POST /api/register
         * ================================
         */

        private static void handleRegister(
                        HttpExchange exchange,
                        UserService userService)
                        throws IOException {

                if (!"POST".equalsIgnoreCase(
                                exchange.getRequestMethod())) {

                        sendResponse(
                                        exchange,
                                        405,
                                        "Method Not Allowed");

                        return;
                }

                Map<String, String> formData = parseFormData(
                                readBody(exchange));

                String name = formData.get("name");

                String email = formData.get("email");

                String password = formData.get("password");

                String confirmPassword = formData.get("confirmPassword");

                if (isBlank(name)
                                || isBlank(email)
                                || isBlank(password)
                                || isBlank(confirmPassword)) {

                        sendResponse(
                                        exchange,
                                        400,
                                        "All fields are required");

                        return;
                }

                if (!password.equals(confirmPassword)) {

                        sendResponse(
                                        exchange,
                                        400,
                                        "Passwords do not match");

                        return;
                }

                if (userService.emailExists(
                                email.trim())) {

                        sendResponse(
                                        exchange,
                                        409,
                                        "Email already exists");

                        return;
                }

                User user = new User(
                                0,
                                name.trim(),
                                email.trim(),
                                password);

                boolean result = userService.registerUser(user);

                if (result) {

                        sendResponse(
                                        exchange,
                                        201,
                                        "Registration Successful");

                } else {

                        sendResponse(
                                        exchange,
                                        500,
                                        "Registration Failed");
                }
        }

        /*
         * ================================
         * USER PROFILE
         * GET /api/user/profile?email=
         * ================================
         */

        private static void handleGetUserProfile(
                        HttpExchange exchange,
                        UserService userService)
                        throws IOException {

                if (!"GET".equalsIgnoreCase(
                                exchange.getRequestMethod())) {

                        sendResponse(
                                        exchange,
                                        405,
                                        "Method Not Allowed");

                        return;
                }

                /*
                 * Verify session.
                 */

                Integer authenticatedUserId = getAuthenticatedUserId(exchange);

                if (authenticatedUserId == null) {

                        sendResponse(
                                        exchange,
                                        401,
                                        "Authentication required");

                        return;
                }

                /*
                 * Get requested email.
                 */

                String email = getQueryParameter(
                                exchange.getRequestURI()
                                                .getRawQuery(),
                                "email");

                if (email == null
                                || email.isBlank()) {

                        sendResponse(
                                        exchange,
                                        400,
                                        "Email is required");

                        return;
                }

                /*
                 * Convert requested email to user ID.
                 */

                int requestedUserId = userService.getUserIdByEmail(
                                email.trim());

                if (requestedUserId <= 0) {

                        sendResponse(
                                        exchange,
                                        404,
                                        "User not found");

                        return;
                }

                /*
                 * Make sure the requested profile
                 * belongs to the logged-in user.
                 */

                if (requestedUserId != authenticatedUserId) {

                        sendResponse(
                                        exchange,
                                        403,
                                        "You are not authorized to access this profile");

                        return;
                }

                UserProfile profile = userService.getUserProfileByEmail(
                                email.trim());

                if (profile == null) {

                        sendResponse(
                                        exchange,
                                        404,
                                        "User not found");

                        return;
                }

                String json = "{"
                                + "\"userId\":"
                                + profile.getUserId()
                                + ","
                                + "\"name\":"
                                + jsonString(profile.getName())
                                + ","
                                + "\"email\":"
                                + jsonString(profile.getEmail())
                                + ","
                                + "\"role\":"
                                + jsonString(profile.getRole())
                                + ","
                                + "\"createdAt\":"
                                + jsonString(profile.getCreatedAt())
                                + "}";

                sendJson(
                                exchange,
                                200,
                                json);
        }

        /*
         * ================================
         * USER ID
         * GET /api/user/id?email=
         * ================================
         */

        private static void handleGetUserId(
                        HttpExchange exchange,
                        UserService userService)
                        throws IOException {

                if (!"GET".equalsIgnoreCase(
                                exchange.getRequestMethod())) {

                        sendResponse(
                                        exchange,
                                        405,
                                        "Method Not Allowed");

                        return;
                }

                /*
                 * Check authentication.
                 */
                Integer authenticatedUserId = getAuthenticatedUserId(exchange);

                if (authenticatedUserId == null) {

                        sendResponse(
                                        exchange,
                                        401,
                                        "Authentication required");

                        return;
                }

                String email = getQueryParameter(
                                exchange.getRequestURI()
                                                .getRawQuery(),
                                "email");

                if (email == null
                                || email.isBlank()) {

                        sendResponse(
                                        exchange,
                                        400,
                                        "Email is required");

                        return;
                }

                int userId = userService.getUserIdByEmail(
                                email.trim());

                if (userId == -1) {

                        sendResponse(
                                        exchange,
                                        404,
                                        "User not found");

                        return;
                }

                /*
                 * User can only access their own ID.
                 */
                if (userId != authenticatedUserId) {

                        sendResponse(
                                        exchange,
                                        403,
                                        "You are not authorized to access this user");

                        return;
                }

                sendResponse(
                                exchange,
                                200,
                                String.valueOf(userId));
        }

        /*
         * ================================
         * GOALS
         * ================================
         */

        private static void handleGoals(
                        HttpExchange exchange,
                        GoalService goalService,
                        UserService userService) throws IOException {

                String method = exchange.getRequestMethod();
                String path = exchange.getRequestURI().getPath();

                if (path.equals("/api/goals")) {
                        if (!"POST".equalsIgnoreCase(method)) {
                                sendResponse(exchange, 405, "Method Not Allowed");
                                return;
                        }

                        createGoal(exchange, goalService, userService);
                        return;
                }

                if (!path.startsWith("/api/goals/")) {
                        sendResponse(exchange, 404, "Goal route not found");
                        return;
                }

                String remainder = path.substring("/api/goals/".length());

                if (remainder.startsWith("user/")) {
                        if (!"GET".equalsIgnoreCase(method)) {
                                sendResponse(exchange, 405, "Method Not Allowed");
                                return;
                        }

                        if (!requireAuthentication(exchange))
                                return;

                        Integer requestedUserId = parseInt(
                                        remainder.substring("user/".length()));

                        if (requestedUserId == null || requestedUserId <= 0) {
                                sendResponse(exchange, 400, "Invalid userId");
                                return;
                        }

                        Integer authenticatedUserId = getAuthenticatedUserId(exchange);

                        if (!requestedUserId.equals(authenticatedUserId)) {
                                sendResponse(exchange, 403,
                                                "You are not authorized to access these goals");
                                return;
                        }

                        List<Goal> goals = goalService.getGoalsByUser(authenticatedUserId);
                        sendJson(exchange, 200, goalsToJson(goals));
                        return;
                }

                Integer goalId = parseInt(remainder);

                if (goalId == null || goalId <= 0) {
                        sendResponse(exchange, 400, "Invalid goalId");
                        return;
                }

                if ("GET".equalsIgnoreCase(method)) {
                        if (!ownsGoal(exchange, goalService, goalId))
                                return;

                        Goal goal = goalService.getGoalById(goalId);
                        sendJson(exchange, 200, goalToJson(goal));
                        return;
                }

                if ("PUT".equalsIgnoreCase(method)) {
                        if (!ownsGoal(exchange, goalService, goalId))
                                return;

                        updateGoal(exchange, goalService, goalId);
                        return;
                }

                if ("DELETE".equalsIgnoreCase(method)) {
                        if (!ownsGoal(exchange, goalService, goalId))
                                return;

                        goalService.deleteGoal(goalId);
                        sendResponse(exchange, 200, "Goal delete request completed");
                        return;
                }

                sendResponse(exchange, 405, "Method Not Allowed");
        }

        /*
         * ================================
         * CREATE GOAL
         * ================================
         */

        private static void createGoal(
                        HttpExchange exchange,
                        GoalService goalService,
                        UserService userService) throws IOException {

                if (!requireAuthentication(exchange))
                        return;

                Map<String, String> data = parseFormData(readBody(exchange));

                String goalName = data.get("goalName");
                String description = data.get("description");
                Double target = parseDouble(data.get("target"));
                LocalDate deadline = parseDate(data.get("deadline"));
                String status = data.get("status");

                if (isBlank(goalName) || target == null || deadline == null) {
                        sendResponse(exchange, 400,
                                        "Required fields: goalName, target, deadline");
                        return;
                }

                if (target <= 0) {
                        sendResponse(exchange, 400, "Target must be greater than zero");
                        return;
                }

                if (isBlank(status)) {
                        status = "NOT_STARTED";
                }

                int authenticatedUserId = getAuthenticatedUserId(exchange);

                Goal goal = new Goal(
                                0,
                                authenticatedUserId,
                                goalName.trim(),
                                description == null ? "" : description.trim(),
                                target,
                                deadline,
                                status.trim());

                goalService.createGoal(goal);

                sendResponse(exchange, 201, "Goal creation request completed");
        }

        /*
         * ================================
         * UPDATE GOAL
         * ================================
         */

        private static void updateGoal(
                        HttpExchange exchange,
                        GoalService goalService,
                        int goalId) throws IOException {

                Goal existing = goalService.getGoalById(goalId);

                if (existing == null) {
                        sendResponse(exchange, 404, "Goal not found");
                        return;
                }

                Map<String, String> data = parseFormData(readBody(exchange));

                String goalName = data.get("goalName");
                String description = data.get("description");
                Double target = parseDouble(data.get("target"));
                LocalDate deadline = parseDate(data.get("deadline"));
                String status = data.get("status");

                if (isBlank(goalName) || target == null || target <= 0
                                || deadline == null || isBlank(status)) {
                        sendResponse(exchange, 400,
                                        "Required fields: goalName, target, deadline, status");
                        return;
                }

                Goal updated = new Goal(
                                goalId,
                                existing.getUserId(),
                                goalName.trim(),
                                description == null ? "" : description.trim(),
                                target,
                                deadline,
                                status.trim());

                goalService.updateGoal(updated);
                sendResponse(exchange, 200, "Goal update request completed");
        }

        /*
         * ================================
         * PROGRESS
         * ================================
         */

        private static void handleProgress(
                        HttpExchange exchange,
                        ProgressService progressService,
                        GoalService goalService) throws IOException {

                String method = exchange.getRequestMethod();
                String path = exchange.getRequestURI().getPath();

                if (!requireAuthentication(exchange))
                        return;

                if (path.equals("/api/progress")) {
                        if (!"POST".equalsIgnoreCase(method)) {
                                sendResponse(exchange, 405, "Method Not Allowed");
                                return;
                        }

                        Map<String, String> data = parseFormData(readBody(exchange));
                        Integer goalId = parseInt(data.get("goalId"));
                        Double percentage = parseDouble(data.get("percentage"));

                        if (goalId == null || percentage == null) {
                                sendResponse(exchange, 400,
                                                "Required fields: goalId, percentage");
                                return;
                        }

                        if (percentage < 0 || percentage > 100) {
                                sendResponse(exchange, 400,
                                                "Progress must be between 0 and 100");
                                return;
                        }

                        if (!ownsGoal(exchange, goalService, goalId))
                                return;

                        progressService.updateProgress(goalId, percentage);
                        sendResponse(exchange, 200,
                                        "Progress update request completed");
                        return;
                }

                if (!path.startsWith("/api/progress/")) {
                        sendResponse(exchange, 404, "Progress route not found");
                        return;
                }

                if (!"GET".equalsIgnoreCase(method)) {
                        sendResponse(exchange, 405, "Method Not Allowed");
                        return;
                }

                Integer goalId = parseInt(
                                path.substring("/api/progress/".length()));

                if (goalId == null || goalId <= 0) {
                        sendResponse(exchange, 400, "Invalid goalId");
                        return;
                }

                if (!ownsGoal(exchange, goalService, goalId))
                        return;

                Progress progress = progressService.getProgressByGoal(goalId);

                if (progress == null) {
                        sendResponse(exchange, 404, "Progress not found");
                } else {
                        sendJson(exchange, 200, progressToJson(progress));
                }
        }

        /*
         * ================================
         * TIME TRACKING
         * ================================
         */

        private static void handleTimeTracking(
                        HttpExchange exchange,
                        TimeTrackingService timeTrackingService,
                        GoalService goalService) throws IOException {

                String method = exchange.getRequestMethod();
                String path = exchange.getRequestURI().getPath();

                if (!requireAuthentication(exchange))
                        return;

                int authenticatedUserId = getAuthenticatedUserId(exchange);

                if (path.equals("/api/time-tracking")) {
                        if (!"POST".equalsIgnoreCase(method)) {
                                sendResponse(exchange, 405, "Method Not Allowed");
                                return;
                        }

                        Map<String, String> data = parseFormData(readBody(exchange));
                        Integer goalId = parseInt(data.get("goalId"));
                        LocalDateTime startTime = parseDateTime(data.get("startTime"));
                        LocalDateTime endTime = parseDateTime(data.get("endTime"));

                        if (goalId == null || startTime == null || endTime == null) {
                                sendResponse(exchange, 400,
                                                "Required fields: goalId, startTime, endTime");
                                return;
                        }

                        if (endTime.isBefore(startTime)) {
                                sendResponse(exchange, 400,
                                                "End time cannot be before start time");
                                return;
                        }

                        if (!ownsGoal(exchange, goalService, goalId))
                                return;

                        TimeEntry entry = new TimeEntry(
                                        0,
                                        authenticatedUserId,
                                        goalId,
                                        startTime,
                                        endTime,
                                        0);

                        timeTrackingService.addTimeEntry(entry);
                        sendResponse(exchange, 201,
                                        "Time entry request completed");
                        return;
                }

                String prefix = "/api/time-tracking/";
                String remainder = path.startsWith(prefix)
                                ? path.substring(prefix.length())
                                : "";

                if (remainder.startsWith("goal/") && remainder.endsWith("/total")) {
                        if (!"GET".equalsIgnoreCase(method)) {
                                sendResponse(exchange, 405, "Method Not Allowed");
                                return;
                        }

                        String goalPart = remainder.substring(
                                        "goal/".length(),
                                        remainder.length() - "/total".length());

                        Integer goalId = parseInt(goalPart);

                        if (goalId == null || goalId <= 0) {
                                sendResponse(exchange, 400, "Invalid goalId");
                                return;
                        }

                        if (!ownsGoal(exchange, goalService, goalId))
                                return;

                        int totalMinutes = timeTrackingService.getTotalMinutesForGoal(goalId);
                        sendJson(exchange, 200,
                                        "{\"goalId\":" + goalId
                                                        + ",\"totalMinutes\":" + totalMinutes + "}");
                        return;
                }

                if (remainder.startsWith("goal/")) {
                        if (!"GET".equalsIgnoreCase(method)) {
                                sendResponse(exchange, 405, "Method Not Allowed");
                                return;
                        }

                        Integer goalId = parseInt(
                                        remainder.substring("goal/".length()));

                        if (goalId == null || goalId <= 0) {
                                sendResponse(exchange, 400, "Invalid goalId");
                                return;
                        }

                        if (!ownsGoal(exchange, goalService, goalId))
                                return;

                        List<TimeEntry> entries = timeTrackingService.getEntriesByGoal(goalId);
                        sendJson(exchange, 200, timeEntriesToJson(entries));
                        return;
                }

                if (remainder.startsWith("user/")) {
                        if (!"GET".equalsIgnoreCase(method)) {
                                sendResponse(exchange, 405, "Method Not Allowed");
                                return;
                        }

                        Integer requestedUserId = parseInt(
                                        remainder.substring("user/".length()));

                        if (requestedUserId == null || requestedUserId <= 0) {
                                sendResponse(exchange, 400, "Invalid userId");
                                return;
                        }

                        if (!requestedUserId.equals(authenticatedUserId)) {
                                sendResponse(exchange, 403,
                                                "You are not authorized to access these time entries");
                                return;
                        }

                        List<TimeEntry> entries = timeTrackingService
                                        .getEntriesByUser(authenticatedUserId);
                        sendJson(exchange, 200, timeEntriesToJson(entries));
                        return;
                }

                Integer entryId = parseInt(remainder);

                if (entryId != null && "DELETE".equalsIgnoreCase(method)) {
                        List<TimeEntry> ownEntries = timeTrackingService
                                        .getEntriesByUser(authenticatedUserId);

                        boolean ownsEntry = ownEntries.stream()
                                        .anyMatch(entry -> entry.getEntryId() == entryId);

                        if (!ownsEntry) {
                                sendResponse(exchange, 404, "Time entry not found");
                                return;
                        }

                        timeTrackingService.deleteTimeEntry(entryId);
                        sendResponse(exchange, 200,
                                        "Time entry delete request completed");
                        return;
                }

                sendResponse(exchange, 404, "Time tracking route not found");
        }

        /*
         * ================================
         * ADMIN
         * ================================
         */

        private static void handleAdmin(
                        HttpExchange exchange,
                        AdminService adminService)
                        throws IOException {

                if (!requireAdmin(exchange))
                        return;

                String method = exchange.getRequestMethod();

                String path = exchange.getRequestURI()
                                .getPath();

                String prefix = "/api/admin";

                String remainder = path.length() > prefix.length()
                                ? path.substring(
                                                prefix.length())
                                : "";

                /*
                 * GOAL PARAMETERS
                 */

                if (remainder.equals(
                                "/goal-parameters")
                                || remainder.equals(
                                                "/goal-parameters/")) {

                        if ("GET".equalsIgnoreCase(method)) {

                                List<GoalParameter> parameters = adminService
                                                .getAllGoalParameters();

                                sendJson(
                                                exchange,
                                                200,
                                                goalParametersToJson(
                                                                parameters));

                                return;
                        }

                        if ("POST".equalsIgnoreCase(method)) {

                                Map<String, String> data = parseFormData(
                                                readBody(exchange));

                                String goalType = data.get("goalType");

                                String trackingMetric = data.get("trackingMetric");

                                String targetUnit = data.get("targetUnit");

                                Integer createdBy = parseInt(
                                                data.get("createdBy"));

                                if (isBlank(goalType)
                                                || isBlank(trackingMetric)
                                                || isBlank(targetUnit)) {

                                        sendResponse(
                                                        exchange,
                                                        400,
                                                        "Required fields: goalType, trackingMetric, targetUnit");

                                        return;
                                }

                                GoalParameter parameter = new GoalParameter(
                                                0,
                                                goalType.trim(),
                                                trackingMetric.trim(),
                                                targetUnit.trim(),
                                                createdBy,
                                                LocalDateTime.now());

                                adminService.createGoalParameter(
                                                parameter);

                                sendResponse(
                                                exchange,
                                                201,
                                                "Goal parameter creation request completed");

                                return;
                        }

                        sendResponse(
                                        exchange,
                                        405,
                                        "Method Not Allowed");

                        return;
                }

                /*
                 * UPDATE / DELETE GOAL PARAMETER
                 */

                if (remainder.startsWith(
                                "/goal-parameters/")) {

                        Integer parameterId = parseInt(
                                        remainder.substring(
                                                        "/goal-parameters/"
                                                                        .length()));

                        if (parameterId == null) {

                                sendResponse(
                                                exchange,
                                                400,
                                                "Invalid parameterId");

                                return;
                        }

                        if ("PUT".equalsIgnoreCase(method)) {

                                Map<String, String> data = parseFormData(
                                                readBody(exchange));

                                String goalType = data.get("goalType");

                                String trackingMetric = data.get("trackingMetric");

                                String targetUnit = data.get("targetUnit");

                                if (isBlank(goalType)
                                                || isBlank(trackingMetric)
                                                || isBlank(targetUnit)) {

                                        sendResponse(
                                                        exchange,
                                                        400,
                                                        "Required fields: goalType, trackingMetric, targetUnit");

                                        return;
                                }

                                adminService.updateGoalParameter(
                                                parameterId,
                                                goalType.trim(),
                                                trackingMetric.trim(),
                                                targetUnit.trim());

                                sendResponse(
                                                exchange,
                                                200,
                                                "Goal parameter update request completed");

                                return;
                        }

                        if ("DELETE".equalsIgnoreCase(method)) {

                                adminService.deleteGoalParameter(
                                                parameterId);

                                sendResponse(
                                                exchange,
                                                200,
                                                "Goal parameter delete request completed");

                                return;
                        }

                        sendResponse(
                                        exchange,
                                        405,
                                        "Method Not Allowed");

                        return;
                }

                /*
                 * DELETE USER
                 */

                if (remainder.startsWith("/users/")) {

                        Integer userId = parseInt(
                                        remainder.substring(
                                                        "/users/".length()));

                        if (userId == null) {

                                sendResponse(
                                                exchange,
                                                400,
                                                "Invalid userId");

                                return;
                        }

                        if (!"DELETE".equalsIgnoreCase(method)) {

                                sendResponse(
                                                exchange,
                                                405,
                                                "Method Not Allowed");

                                return;
                        }

                        adminService.deleteUser(
                                        userId);

                        sendResponse(
                                        exchange,
                                        200,
                                        "User delete request completed");

                        return;
                }

                /*
                 * USAGE LOGS
                 */

                if (remainder.equals(
                                "/usage-logs")
                                || remainder.equals(
                                                "/usage-logs/")) {

                        if ("POST".equalsIgnoreCase(method)) {

                                Map<String, String> data = parseFormData(
                                                readBody(exchange));

                                Integer userId = parseInt(
                                                data.get("userId"));

                                String activity = data.get("activity");

                                if (userId == null
                                                || isBlank(activity)) {

                                        sendResponse(
                                                        exchange,
                                                        400,
                                                        "Required fields: userId, activity");

                                        return;
                                }

                                adminService.addUsageLog(
                                                userId,
                                                activity.trim());

                                sendResponse(
                                                exchange,
                                                201,
                                                "Usage log request completed");

                                return;
                        }

                        if ("GET".equalsIgnoreCase(method)) {

                                List<Map<String, Object>> logs = adminService
                                                .getAllUsageLogs();

                                sendJson(
                                                exchange,
                                                200,
                                                mapsToJson(logs));

                                return;
                        }

                        sendResponse(
                                        exchange,
                                        405,
                                        "Method Not Allowed");

                        return;
                }

                /*
                 * USERS
                 */

                if (remainder.equals("/users")
                                || remainder.equals("/users/")) {

                        if ("GET".equalsIgnoreCase(method)) {

                                List<Map<String, Object>> users = adminService
                                                .getAllUsers();

                                sendJson(
                                                exchange,
                                                200,
                                                mapsToJson(users));

                                return;
                        }

                        sendResponse(
                                        exchange,
                                        405,
                                        "Method Not Allowed");

                        return;
                }

                sendResponse(
                                exchange,
                                404,
                                "Admin route not found");
        }

        /*
         * ================================
         * FRONTEND SERVER
         * ================================
         */

        private static void serveFrontend(
                        HttpExchange exchange)
                        throws IOException {

                if (!"GET".equalsIgnoreCase(
                                exchange.getRequestMethod())) {

                        sendResponse(
                                        exchange,
                                        405,
                                        "Method Not Allowed");

                        return;
                }

                String requestPath = exchange.getRequestURI()
                                .getPath();

                String relativePath;

                if (requestPath == null
                                || requestPath.equals("/")
                                || requestPath.isBlank()) {

                        relativePath = "html/index.html";

                } else {

                        relativePath = requestPath.startsWith("/")
                                        ? requestPath.substring(1)
                                        : requestPath;

                        if (relativePath.startsWith("html/")) {

                                // Already in frontend/html.

                        } else if (relativePath.endsWith(".html")) {

                                relativePath = "html/" + relativePath;
                        }
                }

                Path requestedFile = FRONTEND_PATH
                                .resolve(relativePath)
                                .normalize();

                if (!requestedFile.startsWith(
                                FRONTEND_PATH)) {

                        sendResponse(
                                        exchange,
                                        403,
                                        "Forbidden");

                        return;
                }

                serveFile(
                                exchange,
                                requestedFile);
        }

        /*
         * ================================
         * FILE SERVER
         * ================================
         */

        private static void serveFile(
                        HttpExchange exchange,
                        Path file)
                        throws IOException {

                if (!file.startsWith(
                                FRONTEND_PATH)) {

                        sendResponse(
                                        exchange,
                                        403,
                                        "Forbidden");

                        return;
                }

                if (!Files.exists(file)
                                || !Files.isRegularFile(file)) {

                        sendResponse(
                                        exchange,
                                        404,
                                        "File Not Found");

                        return;
                }

                byte[] bytes = Files.readAllBytes(file);

                exchange.getResponseHeaders().set(
                                "Content-Type",
                                getContentType(file));

                exchange.sendResponseHeaders(
                                200,
                                bytes.length);

                try (OutputStream output = exchange.getResponseBody()) {

                        output.write(bytes);
                }
        }

        /*
         * ================================
         * PORT
         * ================================
         */

        private static int getPort() {

                String port = System.getenv("PORT");

                if (port == null
                                || port.isBlank()) {

                        return 8080;
                }

                try {

                        return Integer.parseInt(
                                        port);

                } catch (NumberFormatException e) {

                        return 8080;
                }
        }

        /*
         * ================================
         * REQUEST HELPERS
         * ================================
         */

        private static String readBody(
                        HttpExchange exchange)
                        throws IOException {

                return new String(
                                exchange.getRequestBody()
                                                .readAllBytes(),
                                StandardCharsets.UTF_8);
        }

        private static Map<String, String> parseFormData(
                        String data) {

                Map<String, String> formData = new HashMap<>();

                if (data == null
                                || data.isBlank()) {

                        return formData;
                }

                String[] pairs = data.split("&");

                for (String pair : pairs) {

                        String[] keyValue = pair.split("=", 2);

                        if (keyValue.length == 2) {

                                String key = URLDecoder.decode(
                                                keyValue[0],
                                                StandardCharsets.UTF_8);

                                String value = URLDecoder.decode(
                                                keyValue[1],
                                                StandardCharsets.UTF_8);

                                formData.put(
                                                key,
                                                value);
                        }
                }

                return formData;
        }

        /*
         * ================================
         * GET QUERY PARAMETER
         * ================================
         */

        private static String getQueryParameter(
                        String query,
                        String parameter) {

                if (query == null
                                || query.isBlank()) {

                        return null;
                }

                String[] pairs = query.split("&");

                for (String pair : pairs) {

                        String[] parts = pair.split("=", 2);

                        if (parts.length == 2
                                        && parts[0].equals(parameter)) {

                                return URLDecoder.decode(
                                                parts[1],
                                                StandardCharsets.UTF_8);
                        }
                }

                return null;
        }

        private static boolean isBlank(
                        String value) {

                return value == null
                                || value.isBlank();
        }

        private static Integer parseInt(
                        String value) {

                if (value == null
                                || value.isBlank()) {

                        return null;
                }

                try {

                        return Integer.parseInt(
                                        value.trim());

                } catch (NumberFormatException e) {

                        return null;
                }
        }

        private static Double parseDouble(
                        String value) {

                if (value == null
                                || value.isBlank()) {

                        return null;
                }

                try {

                        return Double.parseDouble(
                                        value.trim());

                } catch (NumberFormatException e) {

                        return null;
                }
        }

        private static LocalDate parseDate(
                        String value) {

                if (value == null
                                || value.isBlank()) {

                        return null;
                }

                try {

                        return LocalDate.parse(
                                        value.trim());

                } catch (Exception e) {

                        return null;
                }
        }

        private static LocalDateTime parseDateTime(
                        String value) {

                if (value == null
                                || value.isBlank()) {

                        return null;
                }

                try {

                        return LocalDateTime.parse(
                                        value.trim());

                } catch (Exception e) {

                        return null;
                }
        }

        /*
         * ================================
         * CORS
         * ================================
         */

        private static void addCorsHeaders(
                        HttpExchange exchange) {

                exchange.getResponseHeaders().set(
                                "Access-Control-Allow-Origin",
                                "*");

                exchange.getResponseHeaders().set(
                                "Access-Control-Allow-Methods",
                                "GET, POST, PUT, DELETE, OPTIONS");

                exchange.getResponseHeaders().set(
                                "Access-Control-Allow-Headers",
                                "Content-Type, Authorization");
        }

        /*
         * ================================
         * TEXT / JSON RESPONSES
         * ================================
         */

        private static void sendResponse(
                        HttpExchange exchange,
                        int statusCode,
                        String response)
                        throws IOException {

                byte[] bytes = response.getBytes(
                                StandardCharsets.UTF_8);

                exchange.getResponseHeaders().set(
                                "Content-Type",
                                "text/plain; charset=UTF-8");

                exchange.sendResponseHeaders(
                                statusCode,
                                bytes.length);

                try (OutputStream output = exchange.getResponseBody()) {

                        output.write(bytes);
                }
        }

        private static void sendJson(
                        HttpExchange exchange,
                        int statusCode,
                        String json)
                        throws IOException {

                byte[] bytes = json.getBytes(
                                StandardCharsets.UTF_8);

                exchange.getResponseHeaders().set(
                                "Content-Type",
                                "application/json; charset=UTF-8");

                exchange.sendResponseHeaders(
                                statusCode,
                                bytes.length);

                try (OutputStream output = exchange.getResponseBody()) {

                        output.write(bytes);
                }
        }

        /*
         * ================================
         * JSON SERIALIZATION
         * ================================
         */

        private static String goalToJson(
                        Goal goal) {

                return "{"
                                + "\"goalId\":"
                                + goal.getGoalId()
                                + ","
                                + "\"userId\":"
                                + goal.getUserId()
                                + ","
                                + "\"goalName\":"
                                + jsonString(
                                                goal.getGoalName())
                                + ","
                                + "\"description\":"
                                + jsonString(
                                                goal.getDescription())
                                + ","
                                + "\"target\":"
                                + goal.getTarget()
                                + ","
                                + "\"deadline\":"
                                + jsonString(
                                                goal.getDeadline()
                                                                .toString())
                                + ","
                                + "\"status\":"
                                + jsonString(
                                                goal.getStatus())
                                + "}";
        }

        private static String goalsToJson(
                        List<Goal> goals) {

                StringBuilder json = new StringBuilder("[");

                for (int i = 0; i < goals.size(); i++) {

                        if (i > 0) {
                                json.append(',');
                        }

                        json.append(
                                        goalToJson(
                                                        goals.get(i)));
                }

                return json
                                .append(']')
                                .toString();
        }

        private static String progressToJson(
                        Progress progress) {

                return "{"
                                + "\"progressId\":"
                                + progress.getProgressId()
                                + ","
                                + "\"goalId\":"
                                + progress.getGoalId()
                                + ","
                                + "\"progressPercentage\":"
                                + progress.getProgressPercentage()
                                + ","
                                + "\"completionStatus\":"
                                + jsonString(
                                                progress.getCompletionStatus())
                                + ","
                                + "\"updatedAt\":"
                                + jsonString(
                                                progress.getUpdatedAt()
                                                                .toString())
                                + "}";
        }

        private static String timeEntryToJson(
                        TimeEntry entry) {

                return "{"
                                + "\"entryId\":"
                                + entry.getEntryId()
                                + ","
                                + "\"userId\":"
                                + entry.getUserId()
                                + ","
                                + "\"goalId\":"
                                + entry.getGoalId()
                                + ","
                                + "\"startTime\":"
                                + jsonString(
                                                entry.getStartTime()
                                                                .toString())
                                + ","
                                + "\"endTime\":"
                                + jsonString(
                                                entry.getEndTime()
                                                                .toString())
                                + ","
                                + "\"durationMinutes\":"
                                + entry.getDurationMinutes()
                                + "}";
        }

        private static String timeEntriesToJson(
                        List<TimeEntry> entries) {

                StringBuilder json = new StringBuilder("[");

                for (int i = 0; i < entries.size(); i++) {

                        if (i > 0) {
                                json.append(',');
                        }

                        json.append(
                                        timeEntryToJson(
                                                        entries.get(i)));
                }

                return json
                                .append(']')
                                .toString();
        }

        private static String goalParameterToJson(
                        GoalParameter parameter) {

                String createdBy = parameter.getCreatedBy() == null
                                ? "null"
                                : String.valueOf(
                                                parameter.getCreatedBy());

                return "{"
                                + "\"parameterId\":"
                                + parameter.getParameterId()
                                + ","
                                + "\"goalType\":"
                                + jsonString(
                                                parameter.getGoalType())
                                + ","
                                + "\"trackingMetric\":"
                                + jsonString(
                                                parameter.getTrackingMetric())
                                + ","
                                + "\"targetUnit\":"
                                + jsonString(
                                                parameter.getTargetUnit())
                                + ","
                                + "\"createdBy\":"
                                + createdBy
                                + ","
                                + "\"createdAt\":"
                                + jsonString(
                                                parameter.getCreatedAt()
                                                                .toString())
                                + "}";
        }

        private static String goalParametersToJson(
                        List<GoalParameter> parameters) {

                StringBuilder json = new StringBuilder("[");

                for (int i = 0; i < parameters.size(); i++) {

                        if (i > 0) {
                                json.append(',');
                        }

                        json.append(
                                        goalParameterToJson(
                                                        parameters.get(i)));
                }

                return json
                                .append(']')
                                .toString();
        }

        // Serialize lists of map records returned by AdminService.
        private static String mapsToJson(List<Map<String, Object>> records) {

                StringBuilder json = new StringBuilder("[");

                for (int i = 0; i < records.size(); i++) {

                        if (i > 0) {
                                json.append(',');
                        }

                        json.append('{');
                        Map<String, Object> record = records.get(i);
                        int fieldIndex = 0;

                        for (Map.Entry<String, Object> field : record.entrySet()) {

                                if (fieldIndex++ > 0) {
                                        json.append(',');
                                }

                                json.append(jsonString(field.getKey())).append(':');
                                Object value = field.getValue();

                                if (value == null) {
                                        json.append("null");
                                } else if (value instanceof Number || value instanceof Boolean) {
                                        json.append(value);
                                } else {
                                        json.append(jsonString(String.valueOf(value)));
                                }
                        }

                        json.append('}');
                }

                return json.append(']').toString();
        }

        /*
         * ================================
         * JSON STRING ESCAPING
         * ================================
         */

        private static String escapeJson(
                        String value) {

                if (value == null) {
                        return "";
                }

                return value
                                .replace("\\", "\\\\")
                                .replace("\"", "\\\"")
                                .replace("\n", "\\n")
                                .replace("\r", "\\r")
                                .replace("\t", "\\t");
        }

        private static String jsonString(
                        String value) {

                if (value == null) {
                        return "null";
                }

                return "\""
                                + escapeJson(value)
                                + "\"";
        }

        /*
         * ================================
         * CONTENT TYPES
         * ================================
         */

        private static String getContentType(
                        Path file) {

                String name = file.getFileName()
                                .toString()
                                .toLowerCase();

                if (name.endsWith(".html")) {
                        return "text/html; charset=UTF-8";
                }

                if (name.endsWith(".css")) {
                        return "text/css; charset=UTF-8";
                }

                if (name.endsWith(".js")) {
                        return "application/javascript; charset=UTF-8";
                }

                if (name.endsWith(".json")) {
                        return "application/json; charset=UTF-8";
                }

                if (name.endsWith(".png")) {
                        return "image/png";
                }

                if (name.endsWith(".jpg")
                                || name.endsWith(".jpeg")) {

                        return "image/jpeg";
                }

                if (name.endsWith(".svg")) {
                        return "image/svg+xml";
                }

                if (name.endsWith(".ico")) {
                        return "image/x-icon";
                }

                return "application/octet-stream";
        }
}