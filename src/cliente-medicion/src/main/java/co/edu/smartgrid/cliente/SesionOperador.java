package co.edu.smartgrid.cliente;

import java.io.IOException;
import java.net.CookieManager;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Sesión HTTP de un operador: inicia sesión por formulario una vez (como la consola real) y reutiliza la cookie
 * {@code JSESSIONID} en todas las consultas.
 */
public final class SesionOperador {

    private static final Pattern CSRF = Pattern.compile("name=\"_csrf\"[^>]*value=\"([^\"]+)\"|value=\"([^\"]+)\"[^>]*name=\"_csrf\"");
    private static final Pattern POLLING = Pattern.compile("data-polling=\"(\\d+)\"");

    private final HttpClient http;
    private final URI base;

    public SesionOperador(String url) {
        this.base = URI.create(url.endsWith("/") ? url : url + "/");
        this.http = HttpClient.newBuilder().cookieHandler(new CookieManager()).followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(Duration.ofSeconds(5)).build();
    }

    public HttpClient http() {
        return http;
    }

    public URI uri(String ruta) {
        return base.resolve(ruta.startsWith("/") ? ruta.substring(1) : ruta);
    }

    /** Inicia sesión; falla si las credenciales no valen. */
    public void iniciar(String usuario, String clave) throws IOException, InterruptedException {
        HttpResponse<String> pagina = http.send(HttpRequest.newBuilder(uri("/login")).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        Matcher m = CSRF.matcher(pagina.body());
        String csrf = m.find() ? (m.group(1) != null ? m.group(1) : m.group(2)) : null;
        StringBuilder cuerpo = new StringBuilder("username=").append(codificar(usuario)).append("&password=")
                .append(codificar(clave));
        if (csrf != null) {
            cuerpo.append("&_csrf=").append(codificar(csrf));
        }
        HttpResponse<String> r = http.send(HttpRequest.newBuilder(uri("/login"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(cuerpo.toString())).build(), HttpResponse.BodyHandlers.ofString());
        String destino = r.headers().firstValue("Location").orElse("");
        if (r.statusCode() / 100 != 3 || destino.contains("error")) {
            throw new IOException("Inicio de sesión rechazado para " + usuario + " (HTTP " + r.statusCode() + " " + destino + ")");
        }
    }

    /** Intervalo de polling de la consola real ({@code data-polling} de /consola); 1000 ms si no se puede leer. */
    public long pollingDeLaConsola() {
        try {
            HttpResponse<String> r = http.send(HttpRequest.newBuilder(uri("/consola")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            Matcher m = POLLING.matcher(r.body());
            if (r.statusCode() == 200 && m.find()) {
                return Long.parseLong(m.group(1));
            }
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
        }
        return 1000;
    }

    private static String codificar(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }
}
