
const loginForm = document.querySelector("form");

const API_BASE_URL = "https://time-management-goal-setting-tool.onrender.com";

loginForm.addEventListener("submit", async function (event) {
    event.preventDefault();

    const email = document.getElementById("email").value.trim();
    const password = document.getElementById("password").value;

    try {
        const response = await fetch(`${API_BASE_URL}/api/login`, {
            method: "POST",
            headers: {
                "Content-Type": "application/x-www-form-urlencoded"
            },
            body:
                "email=" + encodeURIComponent(email) +
                "&password=" + encodeURIComponent(password)
        });

        const responseText = await response.text();

        let data;

        try {
            data = JSON.parse(responseText);
        } catch {
            data = { message: responseText };
        }

        const message = data.message || "";

        console.log("Login status:", response.status);
        console.log("Login response:", data);

        if (
            response.ok &&
            message.trim().toLowerCase() === "login successful"
        ) {
            localStorage.setItem("userEmail", email);
            window.location.href = "dashboard.html";
            return;
        }

        alert(message || "Login failed. Please try again.");

    } catch (error) {
        console.error("Login error:", error);
        alert("Unable to connect to the server. Please try again.");
    }
});
