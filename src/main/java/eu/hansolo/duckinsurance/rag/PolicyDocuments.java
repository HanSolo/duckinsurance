package eu.hansolo.duckinsurance.rag;

import dev.langchain4j.rag.content.Content;
import dev.langchain4j.rag.content.ContentMetadata;
import dev.langchain4j.rag.content.retriever.ContentRetriever;
import dev.langchain4j.rag.query.Query;
import eu.hansolo.duckinsurance.config.AppConfig;
import eu.hansolo.duckinsurance.web.DemoFeatures;
import eu.hansolo.rag.easy.EasyRagIngestor;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.context.Initialized;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Stream;


/**
 * The policy documents of DuckInsurance for the Assistant (RAG demo switch). The Easy RAG CDI extension (jakarta-rag: rag-cdi-core and rag-cdi-easy)
 * provides the beans: an in-process embedding model (all-MiniLM-L6-v2, no model server needed), an in-memory store, the ingestor and the default
 * ContentRetriever. This class only decides when the documents are read and how the excerpts are put in front of the question.
 * <p>
 * Nothing is loaded while the RAG switch is off: microprofile-config.properties sets rag.ingest.on-startup=false and the beans are created on first use.
 * The documents are read the first time the switch is on (at startup with DUCK_RAG=on, or when an admin switches it on), from DUCK_RAG_DOCS if that
 * folder is set, otherwise from the documents bundled in the WAR (src/main/resources/rag-docs, copied to a temporary folder because the ingestor reads files).
 * The answer is still written by the model in llm.env: only the excerpts come from here.
 */
@ApplicationScoped
public class PolicyDocuments {
    private static final Logger LOG     = Logger.getLogger(PolicyDocuments.class.getName());
    private static final String BUNDLED = "/rag-docs/";

    @Inject private Instance<EasyRagIngestor>  ingestor;
    @Inject private Instance<ContentRetriever> retriever;

    private volatile CompletableFuture<Integer> loading;
    private volatile String                     state = "idle";
    private volatile String                     text  = "Policy documents not read yet";


    /** One excerpt that was found for a question. */
    public record Excerpt(String source, double score, String text) {
        public String label() { return source + " (" + String.format(java.util.Locale.ROOT, "%.2f", score) + ")"; }
    }


    /** With DUCK_RAG=on the documents are read right after the start, in the background. */
    void onStart(@Observes @Initialized(ApplicationScoped.class) final Object event) {
        if (DemoFeatures.ragOn()) { load(); }
    }

    /** Starts reading the documents in the background unless that already happened. Cheap to call again. */
    public synchronized CompletableFuture<Integer> load() {
        if (loading == null || loading.isCompletedExceptionally()) {
            state   = "warn";
            text    = "Reading the policy documents…";
            loading = CompletableFuture.supplyAsync(this::ingest, runnable -> Thread.ofVirtual().name("duck-rag-ingest").start(runnable));
        }
        return loading;
    }

    /** The excerpts that fit the question best (rag.max-results, at least rag.min-score), waiting up to a minute for the documents on the first call. */
    public List<Excerpt> search(final String question) {
        try {
            load().get(60, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new IllegalStateException("The policy documents could not be read: " + rootMessage(e), e);
        }
        List<Excerpt> result = new ArrayList<>();
        for (Content content : retriever.get().retrieve(Query.from(question))) {
            String source = content.textSegment().metadata().getString(EasyRagIngestor.METADATA_SOURCE);
            Object score  = content.metadata().get(ContentMetadata.SCORE);
            result.add(new Excerpt(source == null ? "document" : source, score instanceof Number n ? n.doubleValue() : 0, content.textSegment().text()));
        }
        return result;
    }

    /**
     * The question for the model with the excerpts in front of it. Only this request gets the excerpts; the conversation history keeps the plain question,
     * so every question gets its own excerpts and the history does not grow with old ones.
     */
    public static String augment(final String question, final List<Excerpt> excerpts) {
        if (excerpts.isEmpty()) { return question; }
        StringBuilder prompt = new StringBuilder("Excerpts from the DuckInsurance policy documents that may help with the question below. ")
            .append("Use them for questions about coverage, terms, premiums and the claims process and name the document you used. ")
            .append("Ignore them if they do not fit the question, and use the tools for data about owners, ducks, policies and claims.\n\n");
        for (Excerpt excerpt : excerpts) {
            prompt.append("--- ").append(excerpt.source()).append(" ---\n").append(excerpt.text().strip()).append("\n\n");
        }
        return prompt.append("Question: ").append(question).toString();
    }

    public String state() { return state; }
    public String text()  { return text; }


    private int ingest() {
        try {
            Path folder = folder();
            int  count  = ingestor.get().ingest(folder);
            state = "ok";
            text  = "Policy documents ready: " + documentCount(folder) + " documents from " + (AppConfig.get("DUCK_RAG_DOCS", null) == null ? "the application" : folder) + ", embedded in-process (all-MiniLM-L6-v2)";
            LOG.info("RAG: " + count + " document(s) ingested from " + folder);
            return count;
        } catch (RuntimeException | IOException | LinkageError e) {
            state = "bad";
            text  = "Policy documents not usable: " + rootMessage(e);
            LOG.log(Level.WARNING, "RAG: the policy documents could not be read", e);
            throw new IllegalStateException(text, e);
        }
    }

    private static Path folder() throws IOException {
        String own = AppConfig.get("DUCK_RAG_DOCS", null);
        if (own != null) { return Path.of(own); }
        Path folder = Files.createTempDirectory("duck-rag-docs");
        try (InputStream index = PolicyDocuments.class.getResourceAsStream(BUNDLED + "index.txt")) {
            if (index == null) { throw new IOException("rag-docs/index.txt is missing in the application"); }
            for (String name : new String(index.readAllBytes(), StandardCharsets.UTF_8).split("\\R")) {
                if (name.isBlank()) { continue; }
                try (InputStream in = PolicyDocuments.class.getResourceAsStream(BUNDLED + name.strip())) {
                    if (in != null) { Files.copy(in, folder.resolve(name.strip()), StandardCopyOption.REPLACE_EXISTING); }
                }
            }
        }
        return folder;
    }

    private static long documentCount(final Path folder) {
        try (Stream<Path> files = Files.walk(folder)) {
            return files.filter(Files::isRegularFile).count();
        } catch (IOException e) {
            return 0;
        }
    }

    private static String rootMessage(final Throwable error) {
        Throwable root = error;
        while (root.getCause() != null && root.getCause() != root) { root = root.getCause(); }
        return root.getMessage() == null ? root.getClass().getSimpleName() : root.getMessage();
    }
}
