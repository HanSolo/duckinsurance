# DuckInsurance workshop starter: changes

Built 2026-12-04 from the initial commit and current `main`. Result: the initial project with the look, data, dependencies and non-AI features of `main`, and no AI. It is "step 0" of `duck-insurance-ai-workshop.md`.

## Taken over from main

- **Look:** new white Duck Insurance logo on login (140 px) and sidebar (112 px, 64 px beside the name on screens under 920 px high), favicon SVG/PNG and apple-touch icon, updated `app.css` (only the general part, see below), scrollable sidebar.
- **Dependencies and build:** same versions as main: Jakarta EE 11.0.0, Java 21, compiler plugin 3.13.0, war plugin 3.4.0, MicroProfile OpenAPI API 4.0.2, Payara `server-full:7.2026.10`, hardened Dockerfile (Azul Zulu 21 build stage, Maven 3.9 with retries on HTTP 429, build on the build platform).
- **Port:** 8081 on the host (`.env` `DUCKINSURANCE_PORT`), as in main and the workshop guide.
- **REST:** OpenAPI annotations on every resource, `/openapi` link in the sidebar, `RestApplication.getClasses()` listing the resources.
- **Data:** all planted cases of main (Waddles, the second hook claim CLM-00010, the Okafor pair, Ducky McDuckface's hail claim, physiotherapy policies and claims), `PolicyType.PHYSIO`, guard against seeding twice.
- **Claims:** `Claim.fraudReason`; the rule check writes "[rules] The amount is N% of the coverage…" and the Claims page shows it under the score. Closed claims without a score show "-".
- **Robustness:** caller lookups that do not fail on background threads (`AuditInterceptor`, `ClaimService`), logged errors in `FraudCheck`.
- **Docs:** README and DEMO.md from main without the AI sections, plus a "Workshop starting point" section in the README.

## Left out (added by the workshop steps)

- Packages `mcp`, `chat`, `rag`, `agent`; `config/AppConfig`, `rest/AgentResource`, `security/InternalTokens`, `security/AgentAccess`, `web/DemoFeatures`, `web/FraudAgentBean`.
- Pages `app/chat.xhtml`, `app/agents.xhtml`, the demo switches, the fraud agent status, the Check button, the check-result panel, the physio proposal and the auto-refresh polling on the Claims page.
- Dependencies `mcp-jakarta`, `mcp-jakarta-client`, `jakarta.agentic-ai-api`, `rag-cdi-easy`, `microprofile-config-api` (only `AppConfig` used it); the jakarta-rag build in the Dockerfile.
- `Claim.proposal`, `ClaimService.ruleCheck/markChecking/applyVerdict/agentFailed/proposalBooked`, the bearer-token branch in `AppAuthMechanism`, the role `AGENT` in `web.xml` and `glassfish-web.xml`.
- `llm.env.example`, `microprofile-config.properties`, `rag-docs/`, `policies/`, the AI environment variables in `compose.yaml`, `llm.env` in `.gitignore`.
- Not copied: `.github/workflows/publish-image.yml` (it would publish over `ghcr.io/hansolo/duckinsurance:main` of the sales demo), slide decks, handover/backlog docs, diagrams, the workshop guide itself, `scripts/duckchat.mjs`.

## Where the workshop guide does not match this starter

1. Step 3 lists `config/DataSeeder` (planted cases) as a change. In the starter they are already there.
2. Step 1's `pom.xml` row names only the two MCP libraries. Step 1 also needs `microprofile-config-api` 3.1 (for `AppConfig`, used by `LlmSettings`/`ChatBean`), plus `llm.env`, `compose.yaml` `env_file` and `extra_hosts`.
3. Step 3 does not mention `domain/Claim.proposal` (the physio booking proposal) or `ClaimService.proposalBooked`; both are removed here.
4. Step 4 does not mention the role `AGENT` in `web.xml` and `glassfish-web.xml`.
5. Step 3 needs the compose variables `DUCKCLINIC_MCP_URL`, `PHYSIOCLINIC_MCP_URL`, `WEATHER_MCP_URL`, `DUCK_FRAUD_AGENT`, `DUCK_FRAUD_INVESTIGATE`; step 4 `DUCKCLINIC_REST_URL`, `PHYSIOCLINIC_REST_URL`, `AGENT_SECRET`.

## Verified

`mvn package` builds (WAR without libraries, 146 KB). Deployed on Payara Micro 7.2026.10 at `/` on port 8081: no errors in the log, 13 seeded claims with rule scores and reasons, a new claim gets its score after commit, a customer gets 403 on a decision, `/openapi` answers 200, `/api/mcp` and `/app/chat.xhtml` answer 404. The Docker image was not built here (no Docker daemon in this environment).
