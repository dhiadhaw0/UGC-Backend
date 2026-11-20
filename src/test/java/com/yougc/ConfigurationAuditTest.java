package com.yougc;

import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Audit des secrets et des logs (spec sections 11 et phase 9) : aucun secret dans le dépôt, toutes les variables
 * d'environnement documentées dans {@code .env.example}, aucune donnée personnelle dans les messages de log.
 */
class ConfigurationAuditTest {

    private static final Path MAIN_RESOURCES = Path.of("src/main/resources");
    private static final Pattern SENSITIVE_KEY = Pattern.compile("(?i)(secret|password|token|api-?key|access-?key|private-?key|credentials?)$|\\.key$");
    private static final Pattern PLACEHOLDER = Pattern.compile("\\$\\{([A-Z0-9_]+)(:([^}]*))?}");

    @SuppressWarnings("unchecked")
    private static Map<String, Object> flatten(String file) throws IOException {
        Map<String, Object> out = new LinkedHashMap<>();
        Object loaded = new Yaml().load(Files.readString(MAIN_RESOURCES.resolve(file)));
        flatten("", (Map<String, Object>) loaded, out);
        return out;
    }

    @SuppressWarnings("unchecked")
    private static void flatten(String prefix, Map<String, Object> node, Map<String, Object> out) {
        for (Map.Entry<String, Object> e : node.entrySet()) {
            String key = prefix.isEmpty() ? e.getKey() : prefix + "." + e.getKey();
            if (e.getValue() instanceof Map<?, ?> child) {
                flatten(key, (Map<String, Object>) child, out);
            } else {
                out.put(key, e.getValue());
            }
        }
    }

    // ------------------------------------------------------------------ secrets

    @Test
    void productionConfigurationTakesEverySecretFromTheEnvironmentWithNoDefault() throws IOException {
        List<String> problems = new ArrayList<>();
        for (Map.Entry<String, Object> e : flatten("application-prod.yml").entrySet()) {
            if (!SENSITIVE_KEY.matcher(e.getKey()).find() || e.getValue() == null) {
                continue;
            }
            Matcher m = PLACEHOLDER.matcher(String.valueOf(e.getValue()));
            if (!m.find() || m.group(2) != null) {
                problems.add(e.getKey() + " = " + e.getValue());
            }
        }
        assertThat(problems).as("secrets de production qui ne viennent pas d'une variable obligatoire").isEmpty();
    }

    @Test
    void sharedConfigurationNeverHardCodesASecret() throws IOException {
        List<String> problems = new ArrayList<>();
        for (Map.Entry<String, Object> e : flatten("application.yml").entrySet()) {
            if (!SENSITIVE_KEY.matcher(e.getKey()).find() || e.getValue() == null) {
                continue;
            }
            Matcher m = PLACEHOLDER.matcher(String.valueOf(e.getValue()));
            boolean emptyDefault = m.find() && (m.group(2) == null || m.group(3).isEmpty());
            if (!emptyDefault) {
                problems.add(e.getKey() + " = " + e.getValue());
            }
        }
        assertThat(problems).as("valeurs sensibles écrites en clair dans application.yml").isEmpty();
    }

    @Test
    void localDevelopmentDefaultsAreMarkedAsDevelopmentOnly() throws IOException {
        // seul le profil local peut porter des valeurs de développement ; elles sont signalées comme telles dans le fichier
        String local = Files.readString(MAIN_RESOURCES.resolve("application-local.yml"));
        for (String key : List.of("JWT_SECRET", "ENCRYPTION_KEY")) {
            assertThat(local).as(key).contains("${" + key + ":");
        }
        assertThat(local).contains("DÉVELOPPEMENT uniquement");
        assertThat(Files.readString(MAIN_RESOURCES.resolve("application-prod.yml"))).doesNotContain("DÉVELOPPEMENT");
    }

    @Test
    void everyEnvironmentVariableIsDocumentedInTheExampleFile() throws IOException {
        String example = Files.readString(Path.of(".env.example"));
        Set<String> documented = new TreeSet<>();
        Matcher d = Pattern.compile("(?m)^#?\\s*([A-Z][A-Z0-9_]+)=").matcher(example);
        while (d.find()) {
            documented.add(d.group(1));
        }
        Set<String> used = new TreeSet<>();
        for (String file : List.of("application.yml", "application-prod.yml", "application-local.yml")) {
            Matcher m = PLACEHOLDER.matcher(Files.readString(MAIN_RESOURCES.resolve(file)));
            while (m.find()) {
                used.add(m.group(1));
            }
        }
        // variables propres aux outils (Spring lit SPRING_PROFILES_ACTIVE seul) ou documentées sous un autre nom
        used.removeAll(Set.of("PORT"));
        List<String> missing = used.stream().filter(v -> !documented.contains(v)).toList();
        assertThat(missing).as("variables d'environnement absentes de .env.example").isEmpty();
    }

    @Test
    void theRepositoryIgnoresEnvironmentFilesAndKeys() throws IOException {
        String ignore = Files.readString(Path.of(".gitignore"));
        assertThat(ignore).contains(".env").contains("*.pem").contains("*.key");
        assertThat(ignore).contains("!.env.example");
    }

    @Test
    void noLiveKeyOrPrivateKeyIsCommittedInTheSources() throws IOException {
        Pattern secrets = Pattern.compile("sk_live_|rk_live_|whsec_[A-Za-z0-9]{20,}|AKIA[0-9A-Z]{16}|-----BEGIN (RSA |EC |OPENSSH )?PRIVATE KEY-----|xox[bp]-[0-9]{8,}");
        List<String> leaks = new ArrayList<>();
        try (Stream<Path> files = Files.walk(Path.of("src")); Stream<Path> docs = Stream.of(Path.of("docker-compose.yml"), Path.of(".env.example"))) {
            for (Path file : Stream.concat(files, docs).filter(Files::isRegularFile).toList()) {
                String name = file.toString();
                if (name.endsWith(".png") || name.endsWith(".jar") || name.contains("AccessControlAuditIT") || name.contains("ConfigurationAuditTest")) {
                    continue;
                }
                if (secrets.matcher(Files.readString(file)).find()) {
                    leaks.add(name);
                }
            }
        }
        assertThat(leaks).as("fichiers contenant ce qui ressemble à un secret").isEmpty();
    }

    // ------------------------------------------------------------------ logs

    /**
     * Les logs servent à diagnostiquer, pas à profiler : ni e-mail, ni téléphone, ni adresse, ni mot de passe, ni jeton, ni
     * nom dans un message de log (les identifiants techniques UUID suffisent à retrouver une ressource).
     */
    @Test
    void noLogStatementWritesPersonalData() throws IOException {
        Pattern log = Pattern.compile("(?s)\\blog\\.(info|warn|error|debug|trace)\\((.*?)\\);");
        Pattern personal = Pattern.compile("(?i)\\b(email|e-mail|phone|address|password|passwordHash|token|firstName|lastName|displayName|getEmail|getPhone)\\b");
        List<String> offenders = new ArrayList<>();
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                Matcher m = log.matcher(Files.readString(file));
                while (m.find()) {
                    String call = m.group(2);
                    // le texte du message (premier littéral) peut citer un mot (« e-mail ») : on regarde les ARGUMENTS passés au message
                    int firstQuote = call.indexOf('"');
                    int endLiteral = firstQuote < 0 ? -1 : closingQuote(call, firstQuote);
                    String arguments = endLiteral < 0 ? call : call.substring(endLiteral + 1);
                    if (personal.matcher(arguments).find()) {
                        offenders.add(file.getFileName() + ": " + call.replaceAll("\\s+", " ").trim());
                    }
                }
            }
        }
        assertThat(offenders).as("logs qui écrivent une donnée personnelle").isEmpty();
    }

    private static int closingQuote(String text, int open) {
        for (int i = open + 1; i < text.length(); i++) {
            if (text.charAt(i) == '"' && text.charAt(i - 1) != '\\') {
                return i;
            }
        }
        return -1;
    }
}
