# Time-Management-Goal-Setting-Tool

A full-stack web application designed to help users organize their daily activities, set personal goals, monitor progress, and manage their time effectively.

## 🌟 Features

- **User Authentication:** User registration and secure login.
- **Goal Management:** Create, view, update, and manage personal goals.
- **Progress Tracking:** Monitor goal completion and progress.
- **Time Tracking:** Record and manage time spent on activities.
- **Dashboard:** Access important information and personal activity summaries.
- **Admin Management:** Manage users and goal-related configurations.

## 🛠️ Tech Stack

| Layer | Technologies |
|---|---|
| Frontend | HTML, CSS, JavaScript |
| Backend | Java |
| Database | MySQL-compatible TiDB |
| Database Connectivity | JDBC |
| Deployment | Render |
| Version Control | Git & GitHub |

## 📁 Project Structure

```text
Time-Management-Goal-Setting-Tool/
│
├── database/
│   └── schema.sql
│
├── frontend/
│   ├── css/
│   ├── html/
│   └── js/
│
├── src/
│   ├── admin/
│   ├── database/
│   ├── goal/
│   ├── main/
│   ├── progress/
│   ├── server/
│   ├── timetracking/
│   └── user/
│
├── lib/
├── Dockerfile
└── README.md
```

## ⚙️ Local Setup

1. Clone the repository:

```bash
git clone https://github.com/punnichaudhary10-tech/Time-Management-Goal-Setting-Tool.git
```

2. Open the project in your preferred Java IDE.

3. Configure the database connection using environment variables:

```text
MYSQLHOST
MYSQLPORT
MYSQLDATABASE
MYSQLUSER
MYSQLPASSWORD
```

4. Ensure the MySQL Connector/J library is available.

5. Configure the database using `database/schema.sql`.

6. Build and run the Java backend.

## 🌐 Live Demo

[Time Management & Goal Setting Tool](https://time-management-goal-setting-tool.onrender.com)

## 👥 Project Team

Developed collaboratively as a college team project.

## 🎯 Project Objective

To provide a centralized platform that encourages better time management, structured goal setting, and consistent progress monitoring.

---