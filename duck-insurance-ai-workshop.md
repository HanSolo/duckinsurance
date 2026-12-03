# Teaching an Old Duck New Tricks: the workshop

**Adding AI to a plain Jakarta EE application, in four steps**

DuckInsurance is a small insurer for ducks, written in plain Jakarta EE 11 on Payara 7 and Java 21: Persistence and Data for the database, REST for the API, CDI events and Concurrency for background work, Security for roles, Faces for the web pages. It already has a fraud score, but that score comes from fixed rules in `ClaimService.runFraudCheck`.

In this workshop we teach that application four new tricks, one per step:

| Step | What we add | Demo switch | Start value (env) |
|---|---|---|---|
| 1 | MCP server, MCP client and the Assistant | **AI** | `DUCK_ASSISTANT` (default on) |
| 2 | RAG: the Assistant reads the policy documents | **RAG** | `DUCK_RAG` (default **off**) |
| 3 | The fraud agent, written to the Jakarta Agentic AI spec | **Fraud** | `DUCK_FRAUD_AGENT` (default on) |
| 4 | Agent to agent: three agents settle one referral | **A2A** | `DUCK_AGENTS_TAB` (default on) |

The idea behind all four steps is the same: **the application keeps its rules, the model gets a voice.** Every AI feature calls the same CDI services, runs under the same roles and is limited by the same business rules as the web pages and the REST API.

---

## Before you start

### How attendees follow along

In the finished application all four steps are already in the code. They are not added one after the other; they sit behind four switches at the bottom left of the sidebar (only visible to `admin`). That gives you two ways to run the workshop:

- **Short workshop (60 to 90 minutes): switches plus code reading.** Everyone runs the finished app with all switches off, and you switch on one step at a time. After each switch, you show the result, then open the files listed under "What changed in the code". This needs no Git work.
- **Hands-on workshop (half a day): one starting branch per step.** Attendees start each step from a branch that holds everything up to the previous step and add the new files themselves. These branches do not exist yet. The AI code lives mostly in its own packages (`mcp`, `chat`, `rag`, `agent`), but a few shared files (`pom.xml`, `layout.xhtml`, `claims.xhtml`, `ClaimsBean`, the security classes) would need to be trimmed for each branch.

All file names below are relative to the `duckinsurance-a2a` project, for example `src/main/java/eu/hansolo/duckinsurance/mcp/DuckTools.java`. Packages are shortened to `mcp/DuckTools`.

### What attendees need

| For | Needed |
|---|---|
| All steps | Java 21, Maven, Docker Desktop (or Rancher Desktop). DuckInsurance on port 8081, logins `admin/admin`, `adjuster/adjuster`, `customer/customer` |
| A model | Ollama 0.14 or newer with `ollama pull qwen3.8:27b`, **or** an API key for Claude or an OpenAI-format service. One `llm.env` file is used by every step |
| Step 2 | The Easy RAG CDI extension [jakarta-rag](https://github.com/HanSolo/jakarta-rag). It is not on Maven Central yet: run `mvn install -pl rag-cdi-core,rag-cdi-easy -am` in jakarta-rag (the Dockerfile does this for you) |
| Step 3 | The DuckClinic (port 8080) for the clinic check. The weather check needs only internet access |
| Step 4 | All three apps: DuckClinic (8080), DuckInsurance (8081), Duck Physical Therapy Clinic (8082), with the same model |

The model is chosen in `llm.env`, with the same names in all three applications:

```properties
LLM_PROVIDER=ollama            # ollama | anthropic | openai
LLM_BASE_URL=http://host.docker.internal:11434
LLM_MODEL=qwen3.8:27b
LLM_API_KEY=ollama             # your key for anthropic or openai
# LLM_MAX_TOKENS=4096          # optional
```

Free cloud tiers (for example Groq) hit their rate limits quickly with tool calling; for a room full of people, use a local model or a paid key.

---

## Step 1: Adding AI (MCP server, MCP client and the Assistant)

### Why we add it

The application already has a clean API, but a language model cannot use a REST API without glue code written for that one model. The **Model Context Protocol (MCP)** is the standard way to describe "tools" to a model: name, description, typed parameters. Once DuckInsurance is an MCP server, any MCP client can use it: Claude Desktop, Claude Code, an IDE, or our own Assistant page.

We also want to show that this does not open a back door. The tools call the same CDI services as the REST resources, with the same roles and rules. A customer who asks the Assistant to approve a claim gets the same "no" as a customer who calls the REST API.

### What we add

1. **An MCP server** inside the application, at `/api/mcp`, using the `mcp-jakarta` library. Ten back-office tools (`search_owners`, `list_ducks`, `list_vets`, `list_policies`, `quote_policy`, `issue_policy`, `list_claims`, `submit_claim`, `decide_claim`, `get_stats`).
2. **An MCP client** (`mcp-jakarta-client`), which the Assistant uses to talk to the server. The Assistant does not call the services directly; it goes through MCP like any outside client would.
3. **The Assistant page**: a chat with streaming answers, a tool-calling loop and a "Please confirm" card when a tool would change data.

### Expected result

- The sidebar shows **Assistant**. Both status dots at the top are green: model reachable, MCP endpoint reachable (with the number of tools).
- *"Which ducks does Anna Keller have, and what do their policies cover?"* The model calls `search_owners`, `list_ducks` and `list_policies` and answers. The "tool calls" detail under the answer shows every MCP call.
- *"What would a Pond liability policy for 50000 euro cost for Ducky McDuckface?"* It calls `quote_policy` and answers €350.00, the same number the REST API gives.
- *"Approve claim 3"* as `customer`: refused, "Only adjusters can decide claims". As `adjuster`: it works. The Assistant acts with your role.
- *"Issue a LIABILITY policy with 20000 euro coverage for Ducky McDuckface"*: a yellow **Please confirm** card appears (MCP elicitation). *No* writes nothing, *Yes* issues the policy.

### What changed in the code

| File | Change |
|---|---|
| `pom.xml` | Dependencies `eu.hansolo.mcp:mcp-jakarta:1.1.0` (server) and `eu.hansolo.mcp:mcp-jakarta-client:0.3.0` (client, with JSON-P excluded because Payara provides it) |
| `rest/RestApplication` | Registers the library's `McpResource`, so the endpoint is served at `/api/mcp` |
| `mcp/DuckTools` | **New.** The back-office services as MCP tools |
| `mcp/DuckFailures` | **New.** Decides what the model is told when a tool throws (business errors show their message) |
| `security/InternalTokens` | **New.** Short-lived signed tokens, so the Assistant acts as the logged-in user without knowing a password |
| `security/AppAuthMechanism` | Accepts those bearer tokens next to the session cookie and HTTP Basic |
| `chat/Llm`, `chat/AnthropicLlm`, `chat/OpenAiLlm`, `chat/LlmSettings` | **New.** Model clients (Anthropic Messages API, which Ollama also speaks, and OpenAI Chat Completions) and the settings from `llm.env` |
| `chat/ToolBackend`, `chat/McpToolBackend` | **New.** "Where the tools come from": the tool list and tool calls through the MCP client |
| `chat/AgentLoop` | **New.** The tool-calling loop: ask the model, run the tools it wants, give back the results, repeat |
| `chat/ChatBean`, `chat/ChatRun`, `chat/ModelCheck` | **New.** The page logic: background thread, streaming, confirmation, status checks |
| `app/chat.xhtml`, `WEB-INF/templates/layout.xhtml` | **New** page and its menu entry |

**The MCP endpoint is one line in the REST application.** `rest/RestApplication`:

```java
@Override
public Set<Class<?>> getClasses() {
    return Set.of(AgentResource.class, ClaimResource.class, /* ... */, DomainExceptionMapper.class, McpResource.class);
}
```

**A tool is an annotated method on a CDI bean** that calls the existing service. `mcp/DuckTools`:

```java
@ApplicationScoped
public class DuckTools {
    @Inject private CustomerService customers;
    @Inject private PolicyService   policies;

    @McpTool(name = "search_owners", description = "Searches duck owners by name or e-mail. Without a query it lists all owners.",
             readOnlyHint = McpTool.Hint.TRUE)
    public Owners searchOwners(@McpParam(description = "Part of a name or e-mail address") Optional<String> query) {
        return new Owners(customers.list(query.orElse(null)).stream().map(DuckTools::view).toList());
    }

    @McpTool(name = "quote_policy", description = "Calculates the yearly premium for a policy without issuing it. ...",
             readOnlyHint = McpTool.Hint.TRUE)
    public QuoteView quotePolicy(@McpParam(description = "Duck id") long duckId,
                                 @McpParam(description = "Policy type: VET_CARE, PHYSIO, LIFE, LIABILITY or COOP") PolicyType type,
                                 @McpParam(description = "Coverage amount in euro") double coverage) {
        return new QuoteView(duckId, type.name(), coverage, policies.quote(duckId, type, BigDecimal.valueOf(coverage)).doubleValue());
    }
}
```

Records become the tool's structured result; `Optional` parameters become optional in the schema. The description is what the model reads, so it is written for the model.

**A tool that changes data asks first** (MCP elicitation). It returns a question instead of a result; the client answers and repeats the call with a signed state, so the confirmed arguments are the ones that run:

```java
@McpTool(name = "issue_policy", description = "Issues a new one-year policy for a duck. ... the user is asked to confirm first ...",
         destructiveHint = McpTool.Hint.FALSE)
public ToolResult issuePolicy(long duckId, PolicyType type, double coverage, Optional<LocalDate> startDate, ToolCall call) {
    LocalDate start = startDate.orElseGet(LocalDate::now);
    ToolResult ask = confirm(call, "issue_policy", duckId + "|" + type + "|" + coverage + "|" + start,
                             "Issue a " + type + " policy with " + (long) coverage + " euro coverage for duck " + duckId + "?");
    if (ask != null) return ask;
    return done(json(view(policies.issue(duckId, type, BigDecimal.valueOf(coverage), start))));
}
```

**The Assistant is an MCP client of its own application**, with the user's identity. `chat/ChatBean`:

```java
private McpClient client(Context context, Elicitation.Handler confirmation) {
    McpClient.Builder builder = McpClient.builder(context.endpoint())                       // MCP_SELF_URL, default http://localhost:8080/api/mcp
        .bearerToken(() -> tokens.issue(context.user(), context.groups()))                // the user's roles go with every call
        .clientInfo("duckinsurance-chat", "1.0").timeout(Duration.ofSeconds(30));
    if (confirmation != null) builder.elicitation(confirmation, Elicitation.Mode.FORM);  // shows the "Please confirm" card
    return builder.build();
}
```

**The loop is short.** `chat/AgentLoop.run`, shortened:

```java
for (int round = 1; round <= maxRounds; round++) {
    JsonArray reply = llm.complete(tools, Json.createArrayBuilder(messages).build(), listener::text);
    messages.add(Json.createObjectBuilder().add("role", "assistant").add("content", reply).build());
    boolean asked = false;
    for (JsonValue value : reply) {
        JsonObject block = value.asJsonObject();
        if (!"tool_use".equals(block.getString("type", ""))) continue;
        asked = true;
        ToolBackend.Outcome outcome = backend.call(block.getString("name"), block.getJsonObject("input"));
        results.add(/* tool_result with outcome.text() and outcome.isError() */);
    }
    if (!asked) return new Answer(text(reply), round, false, calls, null);     // no tool wanted: this is the answer
    messages.add(Json.createObjectBuilder().add("role", "user").add("content", results).build());
}
```

Point to make: the Assistant uses the model's **native tool calling**. It does not use the Jakarta Agentic AI spec; that comes in step 3.

**Bonus for the room:** because `/api/mcp` is a standard MCP endpoint (HTTP Basic works too), attendees can connect Claude Code or Claude Desktop to their own DuckInsurance and get the same tools.

---

## Step 2: Adding RAG to the Assistant

### Why we add it

After step 1 the Assistant knows the **data** (owners, ducks, policies, claims), because tools fetch it. It does not know the **rules written in documents**: what the vet care policy covers, why a Mandarin duck costs more, what happens to a duplicate claim. Asked about those, the model guesses, and a confident guess about coverage is worse than no answer.

**Retrieval-augmented generation (RAG)** fixes that: before the question goes to the model, we look up the passages of our own documents that fit the question best and put them in front of it. The model then answers from our text and names the document.

We also want to show that RAG does not need a separate platform. With the Easy RAG CDI extension, the embeddings are computed inside the Jakarta EE application. No vector database and no embedding server.

### What we add

1. **The Easy RAG CDI extension** (`eu.hansolo.rag:rag-cdi-easy`, from [jakarta-rag](https://github.com/HanSolo/jakarta-rag)). It provides CDI beans for an in-process embedding model (all-MiniLM-L6-v2, ONNX), an in-memory store, an ingestor and a default `ContentRetriever` (LangChain4j types).
2. **Six policy documents** in Markdown: general terms, vet care, physiotherapy, liability and coop, premiums, claims process.
3. **One class, `PolicyDocuments`**, that decides when the documents are read and how the excerpts are put in front of the question.
4. **A "Policy documents" section** under each answer, with the excerpts and their scores.

The answer is still written by the model in `llm.env`, whichever it is (it also works with Claude). Only the excerpts come from the extension.

### Expected result

- Switch **RAG** on (as `admin`). The Assistant shows a third status line, "Policy documents ready: 6 documents …, embedded in-process (all-MiniLM-L6-v2)", after a few seconds.
- *"Does the vet care policy pay for physiotherapy?"* The answer comes from `physiotherapy.md`. Open **📄 Policy documents** under the answer to see the excerpts and scores.
- *"Why does a Mandarin duck cost more to insure?"* The answer comes from `premiums.md`, with the same factors as `PremiumCalculator` in the code.
- *"Which ducks does Anna Keller have?"* No excerpt scores high enough (`rag.min-score`), so the model only uses the tools. RAG and tools work side by side.
- *"Is Sir Quacksalot's second hook claim a duplicate, and what happens to duplicates?"* The claims come from a tool, the rule from `claims-process.md`.
- Switch RAG off and ask the first question again: the model guesses.

### What changed in the code

| File | Change |
|---|---|
| `pom.xml` | Dependency `eu.hansolo.rag:rag-cdi-easy` (version property `jakarta-rag.version`) |
| `Dockerfile` | Builds jakarta-rag from GitHub at a fixed commit before the app (not on Maven Central yet) |
| `META-INF/microprofile-config.properties` | `rag.*` settings |
| `src/main/resources/rag-docs/` | **New.** Six Markdown documents and `index.txt` |
| `rag/PolicyDocuments` | **New.** Load on demand, search, put excerpts in front of the question |
| `chat/ChatBean`, `chat/ChatRun` | Add excerpts to the prompt when RAG is on, and keep them for display |
| `app/chat.xhtml` | Third status line and the "Policy documents" section |
| `web/DemoFeatures` | The RAG switch (starts reading the documents when it is switched on) |

**Configuration, not code, sets how retrieval behaves.** `microprofile-config.properties`:

```properties
rag.ingest.on-startup=false   # read the documents only when RAG is switched on
rag.max-results=3             # excerpts per question
rag.min-score=0.70            # below this an excerpt does not count
rag.segment.size=300
rag.segment.overlap=30
```

**The extension's beans are injected.** `rag/PolicyDocuments`:

```java
@ApplicationScoped
public class PolicyDocuments {
    @Inject private Instance<EasyRagIngestor>  ingestor;    // created on first use, so nothing loads while RAG is off
    @Inject private Instance<ContentRetriever> retriever;

    public List<Excerpt> search(final String question) {
        load().get(60, TimeUnit.SECONDS);                     // first call waits for the documents
        List<Excerpt> result = new ArrayList<>();
        for (Content content : retriever.get().retrieve(Query.from(question))) {
            String source = content.textSegment().metadata().getString(EasyRagIngestor.METADATA_SOURCE);
            Object score  = content.metadata().get(ContentMetadata.SCORE);
            result.add(new Excerpt(source, score instanceof Number n ? n.doubleValue() : 0, content.textSegment().text()));
        }
        return result;
    }
}
```

Ingesting is one call: `ingestor.get().ingest(folder)`. The folder is `DUCK_RAG_DOCS` if set (attendees can point it at their own documents), otherwise the bundled documents.

**The excerpts go only into this one request**, not into the conversation history, so every question gets its own excerpts. `PolicyDocuments.augment`:

```java
StringBuilder prompt = new StringBuilder("Excerpts from the DuckInsurance policy documents that may help with the question below. ")
    .append("Use them for questions about coverage, terms, premiums and the claims process and name the document you used. ")
    .append("Ignore them if they do not fit the question, and use the tools for data about owners, ducks, policies and claims.\n\n");
for (Excerpt excerpt : excerpts) {
    prompt.append("--- ").append(excerpt.source()).append(" ---\n").append(excerpt.text().strip()).append("\n\n");
}
return prompt.append("Question: ").append(question).toString();
```

**In the chat, it is one extra line before the loop.** `chat/ChatBean.send`:

```java
String prompt = rag ? withExcerpts(question, current) : question;
AgentLoop loop = new AgentLoop(LlmSettings.create(), new McpToolBackend(client(context, current::ask)), LlmSettings.maxRounds());
current.finish(loop.run(earlier, prompt, current));
```

Things to know: the image grows by about 200 MB because the embedding model is inside it. Redeploying the WAR without restarting Payara breaks RAG (the native ONNX library is already loaded); a container restart is fine.

---

## Step 3: Adding the fraud agent (Jakarta Agentic AI)

### Why we add it

The plain application scores every new claim with fixed rules: a short description with a large amount is suspicious. Rules cannot read, and they cannot ask anyone. An adjuster would call the vet: "did this duck have a wing surgery around that date?"

So we add an **agent**: a piece of code that, on its own, gathers facts from other systems, lets a model judge them, and records the result. It is written to the **Jakarta Agentic AI** specification (draft 1.0.0-M1), so it is a CDI bean with annotated steps, run by the application server, not a framework on the side.

Two rules shape the design, and they are the main lesson of this step:

- **The model judges, the code acts.** The model never writes to the database. It returns a score and a reason; the code stores them, and a human adjuster still decides.
- **The model may ask for more evidence, but only from a fixed list.** It names checks; our code runs them read only.

### What we add

1. **The agent `ClaimFraudAgent`**: `@Agent` with the steps `@Trigger`, `@Action`, `@Decision`, `@Outcome` and `@HandleException`. A CDI event starts it.
2. **The model behind it**: the agent injects the spec's `LargeLanguageModel`. The application supplies its own implementation (`ConfiguredLlm`), so the same `llm.env` works for Ollama, Claude and OpenAI-format services. When the application provides this bean, Payara does not create its own default.
3. **MCP clients to other systems**: the DuckClinic (`find_owners`, `list_visits`), the Duck Physical Therapy Clinic, and a **public weather MCP server** on the internet (Open-Meteo). Here DuckInsurance is the MCP client of servers that other people run.
4. **Pattern signals** counted by code across all claims (`REPEAT_DUCK`, `DUPLICATE_INVOICE`, `SAME_WORDING`, …) and an **investigation round**: the model can ask for up to 3 checks from a fixed list (`OWNER_CLAIMS`, `SIMILAR_CLAIMS`, `OWNER_POLICIES`, `OWNER_OTHER_DUCKS`, `SAME_VET_CLAIMS`, `WEATHER`); the code runs them and asks the model once more.
5. **On the Claims page**: status dots for the clinics and the weather server, a **Check** button per claim, and a panel that shows the signals, the checks and what they found. The list refreshes by itself while a check runs.

### Expected result

- The Claims page shows **Fraud agent (Jakarta Agentic AI)** with three dots: DuckClinic, physical therapy clinic, weather server.
- New claims still get the quick rule-based score first. **Check** asks the agent; the row shows "Checking with the fraud agent…" and updates by itself.
- **Don Quixote** (wing fracture, no clinic record): the score goes up, the reason says the clinic has no matching visit.
- **Sir Quacksalot** or **Bill**: low score, the reason names the matching visit.
- **Waddles**: the code finds `REPEAT_DUCK`, but the clinic has both visits, so the score stays low.
- **Sir Quacksalot, second hook claim (CLM-00010)**: the clinic has the surgery, but `DUPLICATE_INVOICE` and `SAME_WORDING` point to the claim that was already paid. High score.
- **Ducky McDuckface** ("Hailstorm at the pond", Vienna): the agent asks the public weather server what the weather was. No thunderstorm, so no hail: high score. This works even with both clinics stopped.
- Stop the clinic and check a vet claim again: the claim keeps its rule-based score with a note. Nothing breaks.

### What changed in the code

| File | Change |
|---|---|
| `pom.xml` | `jakarta.agentic-ai:jakarta.agentic-ai-api:1.0.0-M1`, scope `provided` (the runtime is in Payara 7.2026.8 and later) |
| `agent/ClaimFraudAgent` | **New.** The agent: trigger, action, decision, outcome, exception handler |
| `agent/ClaimCheckRequest`, `agent/ClinicFacts`, `agent/Verdict` | **New.** The objects passed between the steps, by type |
| `agent/AgentCheck` | **New.** Starts the agent by firing the CDI event on a virtual thread, with a timeout |
| `agent/ConfiguredLlm` | **New.** The application's `LargeLanguageModel` (Ollama, Anthropic, OpenAI format) |
| `agent/ClinicClient`, `agent/PhysioClient`, `agent/McpJson` | **New.** MCP clients for the two clinics |
| `agent/WeatherClient`, `agent/WeatherCheck`, `agent/WeatherUnavailableException` | **New.** MCP client for the public weather server; code reads the weather codes (hail needs code 95 to 99) |
| `agent/PatternSignals`, `agent/FraudInvestigation`, `agent/FraudTrail`, `agent/AgentLog` | **New.** Signals counted by code, the fixed list of checks, the trail for the page, the log |
| `web/FraudAgentBean`, `web/ClaimsBean`, `app/claims.xhtml` | Status dots, Check button, result panel, auto refresh |
| `service/ClaimService` | `markChecking`, `applyVerdict`, `ruleCheck`, `agentFailed` |
| `config/DataSeeder` | The planted cases (Waddles, CLM-00010, the Okafor pair, Ducky McDuckface's hail claim) |

**The agent is a CDI bean with annotated steps.** `agent/ClaimFraudAgent`, shortened:

```java
@Agent
public class ClaimFraudAgent {
    @Inject private LargeLanguageModel model;     // the spec's model interface; supplied by ConfiguredLlm
    @Inject private ClinicClient       clinic;
    @Inject private PhysioClient       physio;
    @Inject private ClaimService       claims;

    @Trigger
    void start(ClaimCheckRequest request) { /* a check was requested */ }

    @Action
    ClinicFacts askClinic(ClaimCheckRequest request) {
        // asks both clinics over MCP; a clinic that is down counts as "unknown", not "suspicious"
        return new ClinicFacts(/* claim text, visits, appointments near the incident, ... */);
    }

    @Decision
    Result judge(ClinicFacts facts) {
        String answer = model.query(prompt);      // the model answers with JSON: {"score": .., "reason": .., "investigate": [..]}
        // if it named checks: run them in code, ask the model once more with the evidence
        return new Result(true, verdict);         // the Verdict travels on to the outcome
    }

    @Outcome
    void record(ClaimCheckRequest request, Verdict verdict) {
        claims.applyVerdict(request.claimId(), verdict.score(), "[" + verdict.source() + "] " + verdict.reason(), verdict.proposal());
    }

    @HandleException
    void fallBack(RuntimeException e, ClaimCheckRequest request) {
        // no clinic reachable: rule-based check; model failed: keep the rule score and note why
    }
}
```

The steps run in the order trigger, action, decision, outcome. Each step receives the objects the earlier steps returned, matched by type.

**A CDI event starts the workflow.** `agent/AgentCheck`:

```java
@Inject private Event<ClaimCheckRequest> requests;

executor.submit(() -> {
    Future<?> workflow = executor.submit(() -> requests.fire(new ClaimCheckRequest(claimId)));
    workflow.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);   // a model that never answers cannot block the claim
});
```

**The application supplies the model.** `agent/ConfiguredLlm`:

```java
@ApplicationScoped
public class ConfiguredLlm implements LargeLanguageModel {
    @Override public String query(final String prompt) {
        final String provider = setting("LLM_PROVIDER", "ollama").toLowerCase();
        return switch (provider) {
            case "ollama"              -> ollama(prompt);     // /api/chat
            case "anthropic", "claude" -> anthropic(prompt);  // /v1/messages
            case "openai"              -> openai(prompt);     // {base}/chat/completions
            default -> throw new LLMException("Unknown LLM_PROVIDER '" + provider + "'; use ollama, anthropic or openai");
        };
    }
}
```

Why our own bean: Payara 7.2026.10's built-in model backend knows Ollama, Anthropic and Vertex, but no OpenAI-format provider. The agents do not notice the difference; they still inject `LargeLanguageModel`.

**Calling another system's MCP server takes a few lines.** `agent/ClinicClient`:

```java
public List<String> visits(long duckId) {
    JsonObject result = call("list_visits", Json.createObjectBuilder().add("duckId", duckId).build());
    // ... turn result.getJsonArray("visits") into "date: description" lines
}

private McpClient client() {
    return McpClient.builder(endpoint())                      // DUCKCLINIC_MCP_URL
        .clientInfo("duckinsurance-fraud-agent", "1.0").timeout(Duration.ofSeconds(10)).build();
}
```

`WeatherClient` is the same pattern against `https://open-meteo.caseyjhand.com/mcp` (tools `openmeteo_search_locations` and `openmeteo_get_historical`). Set `WEATHER_MCP_URL` to use another copy of that server, or `off` to switch the weather check off.

**The model chooses checks, the code runs them.** `agent/FraudInvestigation`:

```java
public enum Check {
    OWNER_CLAIMS("every other claim of this owner, on any duck"),
    SIMILAR_CLAIMS("claims of any owner with a similar description"),
    OWNER_POLICIES("the owner's policies with their start dates"),
    OWNER_OTHER_DUCKS("the visits of the owner's other ducks at the DuckClinic"),
    SAME_VET_CLAIMS("other claims that name the same vet"),
    WEATHER("the real weather in the owner's town around the incident date, from a public weather service; ...");
}
```

The model writes the names in its JSON answer (`"investigate": ["WEATHER", "OWNER_CLAIMS"]`); the code runs at most `MAX_CHECKS = 3` and sends the evidence back for a final answer. This deliberately avoids native tool calling, so it works the same with every model, including small local ones. If a claim names a weather event and the model forgets to ask, the insurer's rule adds `WEATHER` anyway.

Discussion point for the room: the draft spec defines the agent's lifecycle and the model interface. Which tools the model may use, and the limits around them, are still your code.

---

## Step 4: Adding the agent-to-agent workflow

### Why we add it

Real cases cross company borders. When a vet refers a duck to physiotherapy, three parties are involved: the vet clinic writes the referral, the therapy clinic plans the sessions, and the insurer decides whether it pays. Today that is phone calls and faxes. If each party has an agent, the agents can settle it among themselves, while every party keeps its own rules, its own data and its own model.

The lessons of this step:

- **Each agent has its own policy in words (for the model) and hard limits in code (which the model cannot override).**
- **Share as little as possible.** The insurer asks for the referral document only when its rule needs it, and the vet clinic asks for confirmation before releasing it.
- **Agents can ask back in the middle of a call.** MCP's multi round-trip requests (`input_required`) let a server ask a question and get the answer without a session or a second tool.

### What we add

On the DuckInsurance side:

1. **Partner tools**, MCP tools that other institutions' agents call: `request_preauthorization`, `submit_provider_claim`, `release_preauthorization`, `get_preauthorization`. They are tasks, not CRUD: the answer can be APPROVED, PARTIAL, DENIED or "I need the referral document".
2. **A second agent, `PreauthAgent`**, built exactly like the fraud agent (`@Agent`, trigger, action, decision, outcome). The code computes the limits; the model decides the number of sessions inside them.
3. **A role `AGENT`** for the clinics' agents, which can use the partner tools and nothing else.
4. **The Agents page**: three status dots, a start button, the merged conversation of all three agents, referrals and pre-authorizations.
5. **The link back to step 3**: each billed session becomes a claim, and the fraud agent checks it against the clinics.

In the other two applications (separate repositories, not part of DuckInsurance): the DuckClinic's `ReferralAgent` (Jakarta EE, `@Agent`) with the tools `get_referral_document` and `report_referral_status`, and the therapy clinic's `TherapyAgent` (Quarkus, a plain class with the same steps, because Quarkus has no runtime for the draft spec) with `propose_treatment_plan`, `get_plan_status`, `cancel_referral` and `complete_appointment`.

### Expected result

On the **Agents** page (as `admin` or `adjuster`), with all three apps running:

1. **Start referral for Sir Quacksalot.** The Clinic Agent reads his visits, asks its model whether physiotherapy makes sense and hands the referral to the Therapy Agent, sharing only the diagnosis and the number of sessions.
2. The Therapy Agent picks a treatment, finds free slots in code and asks the Insurance Agent "will you pay?", **without** the referral document.
3. The insurer's rule says the document is required, so it **asks back inside the same call**. The Therapy Agent asks the Clinic Agent, which asks back in turn: "do you confirm the release?". Two nested questions, answered in the middle of calls, no session anywhere.
4. The insurer computes the limits (remaining coverage, at most 6 sessions, at most 75 EUR per session). Hydrotherapy costs 85 EUR, so expect **PARTIAL**: all sessions at 75 EUR. Only the approved sessions are booked; the clinic shows SCHEDULED.
5. **Complete next session**: the Therapy Agent bills the insurer, a claim appears under Claims, and the fraud agent from step 3 checks it.
6. **Start referral for Don Quixote**: his only visit is more than a year old, so the Clinic Agent declines by its own rule, without asking the model. The other agents stay silent.
7. **Cancel referral**: open sessions are cancelled, the insurer releases the reserved coverage (`release_preauthorization`).

### What changed in the code

| File | Change |
|---|---|
| `mcp/PartnerTools` | **New.** The tools the clinics' agents call; asks for the referral document with `input_required` |
| `agent/PreauthAgent` | **New.** The insurer's agent (Jakarta Agentic AI, same pattern as the fraud agent) |
| `agent/PreauthRequest`, `PreauthFacts`, `PreauthAnswer`, `PreauthStore` | **New.** Request, computed limits, answer, in-memory store |
| `agent/PreauthPolicy`, `resources/policies/insurer-agent-policy.md` | **New.** Limits in code and the policy in words |
| `security/AgentAccess`, `security/AppAuthMechanism` | **New** role `AGENT` for `clinic-agent:SECRET` and `therapy-agent:SECRET` (`AGENT_SECRET`) |
| `rest/AgentResource`, `app/agents.xhtml` | **New.** The page and its REST calls under `/api/agent` (merged timeline, start referral, complete session, cancel, reset log) |
| `agent/PartnerDirectory` | **New.** Plain REST calls to the two clinics for the Agents page: their agent logs and the start, complete and cancel buttons |

**A partner tool starts the agent and can ask back.** `mcp/PartnerTools.requestPreauthorization`, shortened:

```java
@McpTool(name = "request_preauthorization", description = "A clinic asks whether DuckInsurance will pay for a treatment plan. ...")
public ToolResult requestPreauthorization(String referralId, String ownerLastName, String duckName, /* ... */,
                                          Optional<String> referralDocument, ToolCall call) {
    requireAgent();                                                    // role AGENT or ADMIN only
    // ... read the answer to an earlier question, if this is the repeated call
    requests.fire(request);                                            // runs PreauthAgent
    PreauthAnswer result = store.takeAnswer(correlation);

    boolean missingDocument = result.status().equals("NEEDS_INFO") && result.missing().contains(DocumentForm.KEY);
    if (missingDocument && answer.isEmpty() && call.clientSupports("elicitation")) {
        // ask inside this call: the caller answers and repeats the call with the answer and the signed state
        return ToolResult.ask(InputRequests.of(DocumentForm.KEY, DocumentForm.form(result.reason())), states.sign(arguments, context));
    }
    return ToolResult.structured(json(result, /* reference */));
}
```

**Rules first, model second.** `agent/PreauthAgent`:

```java
@Decision
Result judge(PreauthFacts facts) {
    if (facts.blocker() != null) {   // NO_POLICY, WAITING_PERIOD, NEEDS_DOCUMENT, EXHAUSTED: the code answers, no model needed
        return new Result(true, facts.blocker().equals("NEEDS_DOCUMENT") ? needsInfo(facts) : denied(facts, facts.message()));
    }
    String prompt = """
            %s
            ... The limits below were calculated by the code and are final ...
            Limits: at most %d session(s) can be approved, the insurer pays %s EUR per session.
            Decide how many sessions to approve (0 to %d). Answer only with JSON: {"approvedSessions": <number>, "reason": "..."}
            """.formatted(PreauthPolicy.text(), /* ... */);
    return new Result(true, parse(model.query(prompt), facts));   // parse() clamps the answer to the limits
}
```

**The loop closes in step 3.** `PartnerTools.submitProviderClaim` files the claim through the normal `ClaimService` and starts the fraud agent:

```java
Claim claim = claims.submit(pre.policyId(), description, claimed, sessionDate, null);
checkNote = check.start(claim.getId()) ? " The fraud check is running and will ask the clinics to confirm the visit." : " ...";
```

**Agents get their own role.** `security/AgentAccess`:

```java
private static final Set<String> AGENTS = Set.of("clinic-agent", "therapy-agent");
// "Authorization: Bearer clinic-agent:SECRET" -> identity with the role AGENT
return Optional.of(new InternalTokens.Identity(agent, Set.of("AGENT")));
```

**A note on the name.** "Agent to agent" here means agents talking over **MCP tools**. It is not Google's / the Linux Foundation's **A2A protocol** (agent cards, tasks, `/.well-known/agent.json`). Say so in the room: people who know A2A will ask. A good discussion point is why MCP was enough here (tools as tasks, `input_required` for questions back, a status tool plus a callback for long work) and where A2A would add something.

---

## Known limits to mention

- The Jakarta Agentic AI API is a draft (1.0.0-M1). Annotations and behaviour may change before 1.0.
- Conversation logs, referrals and pre-authorizations live in memory. A restart of one app loses its part; visits, appointments and claims stay in the databases.
- The apps match ducks by owner last name plus duck name. Two owners with the same last name and a duck of the same name would be confused.
- A shared secret in an environment variable (`AGENT_SECRET`) and unauthenticated clinic MCP endpoints are demo simplifications.
- The public weather server is run by a private person, with no SLA and non-commercial terms. If it is down, the check says the weather is unknown and the claim is judged without it.
