package com.freelasatende.service.impl;

import com.freelasatende.policy.OperationalSafetyPolicy;
import com.freelasatende.util.RedatorSegredos;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class MlLabCorpusService {

    private static final Set<String> TEXT_EXTENSIONS = Set.of(
        ".md", ".txt", ".json", ".jsonl", ".log", ".html", ".yml", ".yaml", ".properties"
    );
    private static final Pattern SECRET_PATTERN = Pattern.compile(
        "(?i)(api[-_ ]?key|token|senha|password|cookie|authorization|bot[-_ ]?token|chat[-_ ]?id)\\s*[:=]\\s*[^\\s,;}{]+"
    );

    private static final Pattern NOME_SENSIVEL = Pattern.compile(
        "cookie|session|sess[aã]o|token|secret|credential|auth|mfa|otp|senha|password|memoria-contexto|\\.(key|pem)$"
    );
    // O limite de bytes pode cortar o objeto antes do campo name ou da aspa final.
    private static final Pattern SEGREDO_JSON = Pattern.compile(
        "(?i)(\"(?:value|sid|sgcn|[^\"\\\\]*?(?:cookie|session|sessao|token|secret|credential|auth|mfa|otp|senha|password|"
        + "api[-_ ]?key|chat[-_ ]?id|cf_clearance|phpsessid)[^\"\\\\]*+)\"\\s*+:\\s*+)"
        + "(?:\"(?:[^\"\\\\]++|\\\\.)*+\"?|[^\\s,{}\\[\\]]++)"
    );

    private final OperationalSafetyPolicy operationalSafetyPolicy;

    @Value("${ml-lab.corpus.source-roots:data,target,captures,data/ml-lab/ingest}")
    private String sourceRoots;

    @Value("${ml-lab.corpus.max-files:500}")
    private int maxCorpusFiles;

    @Value("${ml-lab.corpus.max-bytes-per-file:8000}")
    private int maxBytesPerFile;

    public Snapshot carregar() {
        List<String> snippets = new ArrayList<>();
        List<String> roots = parseRoots(sourceRoots);
        int limit = Math.max(10, maxCorpusFiles);
        int perFileLimit = Math.max(1, maxBytesPerFile);
        for (String rootText : roots) {
            if (snippets.size() >= limit) break;
            Path root = Path.of(rootText);
            if (!caminhoPermitido(root) || !Files.exists(root, LinkOption.NOFOLLOW_LINKS)) {
                continue;
            }
            try (var stream = Files.walk(root, 4)) {
                stream.filter(path -> Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
                    .filter(path -> snippets.size() < limit)
                    .filter(this::arquivoTextoPermitido)
                    .filter(path -> !path.toString().contains("/profiles/"))
                    .filter(path -> !path.toString().contains("/node_modules/"))
                    .filter(path -> !path.toString().contains("/.git/"))
                    .limit(limit - snippets.size())
                    .forEach(path -> snippets.add(snippet(path, perFileLimit)));
            } catch (Exception e) {
                snippets.add("Fonte indisponivel " + root + ": " + RedatorSegredos.mensagemSegura(e));
            }
        }
        List<String> limpos = snippets.stream()
            .filter(text -> text != null && !text.isBlank())
            .map(this::redigirSegredos)
            .toList();
        String summary = "Fontes lidas: " + roots + ". Arquivos uteis: " + limpos.size()
            + ". " + operationalSafetyPolicy.labCorpusSummarySuffix();
        return new Snapshot(summary, limpos.stream().limit(60).toList());
    }

    public String contexto(Snapshot corpus, int ciclo) {
        if (corpus == null || corpus.snippets().isEmpty()) {
            return "";
        }
        int total = corpus.snippets().size();
        int start = Math.floorMod(ciclo - 1, total);
        List<String> selected = new ArrayList<>();
        for (int i = 0; i < Math.min(6, total); i++) {
            selected.add(corpus.snippets().get((start + i) % total));
        }
        return String.join("\n\n---\n\n", selected);
    }

    private boolean caminhoPermitido(Path path) {
        for (Path p = path.normalize(); p != null; p = p.getParent()) {
            if (Files.isSymbolicLink(p) || (p.getFileName() != null && p.getFileName().toString().startsWith("."))) {
                return false;
            }
        }
        return true;
    }

    private boolean arquivoTextoPermitido(Path path) {
        String lower = path.getFileName().toString().toLowerCase(Locale.ROOT);
        return !NOME_SENSIVEL.matcher(lower).find() && caminhoPermitido(path)
            && TEXT_EXTENSIONS.stream().anyMatch(lower::endsWith);
    }

    private String snippet(Path path, int limit) {
        try (var input = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
            String text = new String(input.readNBytes(limit), StandardCharsets.UTF_8);
            return path + "\n" + limitar(text.replace('\u0000', ' '), limit);
        } catch (Exception e) {
            return path + "\nErro ao ler: " + RedatorSegredos.mensagemSegura(e);
        }
    }

    private String redigirSegredos(String text) {
        String seguro = SEGREDO_JSON.matcher(text).replaceAll("$1\"<redigido>\"");
        return SECRET_PATTERN.matcher(RedatorSegredos.mascarar(seguro)).replaceAll("$1=<redigido>");
    }

    private List<String> parseRoots(String raw) {
        LinkedHashSet<String> roots = new LinkedHashSet<>();
        if (raw != null) {
            for (String part : raw.split(",")) {
                String trimmed = part.trim();
                if (!trimmed.isBlank()) roots.add(trimmed);
            }
        }
        roots.add("data/ml-lab/ingest");
        return new ArrayList<>(roots);
    }

    private String limitar(String text, int max) {
        if (text == null) return "";
        String trimmed = text.trim();
        return trimmed.length() <= max ? trimmed : trimmed.substring(0, max) + "...";
    }

    public record Snapshot(String summary, List<String> snippets) {}
}
