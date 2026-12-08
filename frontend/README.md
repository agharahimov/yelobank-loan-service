# YeloBank loan frontend

With the backend gateway running at `http://127.0.0.1:18080`, run this from the repository root using Node.js 20 or later.

```sh
npm start --prefix frontend
```

Open `http://127.0.0.1:4173`. The frontend binds to loopback and proxies auth and loan API calls to the local gateway. Use `FRONTEND_PORT` to select another loopback port if needed.

Create a customer account using synthetic details and files. To use the review queue, sign in with an existing loan officer or admin account. Account roles and loan actions are authorized by the gateway and loan service.

The registration form checks the length of the UTF-8 encoded password against BCrypt's 72-byte limit. Server-side handling of the BCrypt length issue remains a prerequisite for public deployment. [CVE-2025-22228](https://spring.io/security/cve-2025-22228/)
