package br.com.duplicataescritural.signataria.registro.api;

import java.io.IOException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Map;
import java.util.Set;

import br.com.duplicataescritural.signataria.escrituracao.dominio.Cnpj;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.cfg.CoercionAction;
import tools.jackson.databind.cfg.CoercionInputShape;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.type.LogicalType;

public final class PadroesRde {
    public static final String CNPJ = "[A-Za-z0-9]{12}[0-9]{2}";
    public static final String PROCESSAMENTO = "[A-Za-z0-9_-]{20}";
    public static final String OPT_IN = "[A-Za-z0-9._~-]{1,37}";
    public static final String UUID_PUBLICO = "[a-fA-F0-9]{8}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{12}";
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, DeserializationFeature.FAIL_ON_TRAILING_TOKENS,
                    DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .withCoercionConfig(LogicalType.Textual, config -> config
                    .setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
                    .setCoercion(CoercionInputShape.Float, CoercionAction.Fail))
            .withCoercionConfig(LogicalType.Float, config -> config.setCoercion(CoercionInputShape.String, CoercionAction.Fail))
            .build();

    private PadroesRde() { }

    public static void aceitarJson(HttpServletRequest pedido) {
        var valores = Collections.list(pedido.getHeaders(HttpHeaders.ACCEPT));
        if (valores.isEmpty()) {
            return;
        }
        try {
            var melhor = MediaType.parseMediaTypes(valores).stream()
                    .filter(media -> media.isCompatibleWith(MediaType.APPLICATION_JSON))
                    .max(Comparator.comparingInt(PadroesRde::especificidade).thenComparingDouble(MediaType::getQualityValue));
            if (melhor.filter(media -> media.getQualityValue() > 0).isPresent()) {
                return;
            }
        } catch (IllegalArgumentException invalido) {
            throw new Rejeicao(HttpStatus.NOT_ACCEPTABLE);
        }
        throw new Rejeicao(HttpStatus.NOT_ACCEPTABLE);
    }

    private static int especificidade(MediaType media) {
        if (media.isWildcardType()) return 0;
        return media.isWildcardSubtype() ? 1 : 2;
    }

    public static <T> T corpo(HttpServletRequest pedido, Class<T> tipo) throws IOException {
        return lerCorpo(pedido, tipo, false);
    }

    public static <T> T corpoComNumeros(HttpServletRequest pedido, Class<T> tipo) throws IOException {
        return lerCorpo(pedido, tipo, true);
    }

    private static <T> T lerCorpo(HttpServletRequest pedido, Class<T> tipo, boolean permiteNumeros) throws IOException {
        try {
            if (pedido.getContentType() == null
                    || !MediaType.APPLICATION_JSON.equalsTypeAndSubtype(MediaType.parseMediaType(pedido.getContentType()))) {
                throw new Rejeicao(HttpStatus.UNSUPPORTED_MEDIA_TYPE);
            }
        } catch (IllegalArgumentException invalido) {
            throw new Rejeicao(HttpStatus.UNSUPPORTED_MEDIA_TYPE);
        }
        try {
            var raiz = JSON.readTree(pedido.getInputStream());
            exigir(raiz != null && raiz.isObject());
            validarTipos(raiz, permiteNumeros);
            return JSON.treeToValue(raiz, tipo);
        } catch (JacksonException invalido) {
            throw new Rejeicao(HttpStatus.BAD_REQUEST);
        }
    }

    private static void validarTipos(JsonNode valor, boolean permiteNumeros) {
        if (valor.isObject()) {
            valor.forEach(campo -> validarTipos(campo, permiteNumeros));
        } else {
            exigir(valor.isString() || permiteNumeros && valor.isNumber());
        }
    }

    public static void semCorpo(HttpServletRequest pedido) throws IOException {
        exigir(pedido.getInputStream().read() == -1);
    }

    public static Map<String, String[]> query(HttpServletRequest pedido, String... aceitos) {
        var permitidos = Set.copyOf(Arrays.asList(aceitos));
        var parametros = pedido.getParameterMap();
        parametros.forEach((nome, valores) -> exigir(permitidos.contains(nome) && valores.length == 1));
        return parametros;
    }

    public static String valor(Map<String, String[]> query, String nome) {
        var valores = query.get(nome);
        return valores == null ? null : valores[0];
    }

    public static int positivo(String valor, int padrao, int maximo) {
        if (valor == null) {
            return padrao;
        }
        exigir(valor.matches("[0-9]{1,10}"));
        long numero = Long.parseLong(valor);
        exigir(numero >= 1 && numero <= maximo);
        return (int) numero;
    }

    public static Cnpj cnpj(String valor) {
        exigir(valor != null && valor.matches(CNPJ));
        try {
            return new Cnpj(valor);
        } catch (IllegalArgumentException invalido) {
            throw new Rejeicao(HttpStatus.BAD_REQUEST);
        }
    }

    public static LocalDate data(String valor) {
        exigir(valor != null && valor.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}") && !valor.startsWith("0000"));
        try {
            return LocalDate.parse(valor);
        } catch (DateTimeParseException invalida) {
            throw new Rejeicao(HttpStatus.BAD_REQUEST);
        }
    }

    public static String referenciaOptIn(String valor) {
        exigir(valor.matches(OPT_IN) && !valor.equals(".") && !valor.equals(".."));
        return valor;
    }

    public static String referenciaProcessamento(String valor) {
        exigir(valor != null && valor.matches(PROCESSAMENTO));
        return valor;
    }

    public static String codigo(String valor) {
        exigir(valor != null && !valor.isBlank() && valor.codePointCount(0, valor.length()) <= 40
                && valor.indexOf(0) < 0);
        return valor;
    }

    public static void exigir(boolean valido) {
        if (!valido) {
            throw new Rejeicao(HttpStatus.BAD_REQUEST);
        }
    }

    public static final class Rejeicao extends RuntimeException {
        private final HttpStatus status;

        public Rejeicao(HttpStatus status) { this.status = status; }

        public HttpStatus status() { return status; }
    }
}
