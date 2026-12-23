package br.com.duplicataescritural.regulacao;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.DateTimeException;
import java.text.Normalizer;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

record CatalogoRegulatorio(String revisao, List<CatalogoRegulatorio.Evidencia> evidencias) {
    private static final int TAMANHO_MAXIMO = 1024 * 1024;
    private static final String CABECALHO = "id\ttipo\torgao\tdocumento\tedicao\tconsultadoEm\tvigenteDesde\tvigenteAte"
            + "\tcoberturaDesde\tcoberturaAte\tsha256Fonte\turl\tlocalizador\tnota";
    private static final Set<String> ORIGENS = Set.of(
            "www.planalto.gov.br", "www2.camara.leg.br", "www.bcb.gov.br", "normativos.bcb.gov.br", "www.b3.com.br");
    private static final Set<String> TERMOS_COMUNS = Set.of(
            "a", "as", "o", "os", "de", "da", "das", "do", "dos", "e", "em", "na", "nas", "no", "nos",
            "para", "por", "que", "qual", "quais", "um", "uma", "sobre");
    private static final Pattern MARCAS = Pattern.compile("\\p{M}+|[ºª]");
    private static final Pattern SEPARADORES = Pattern.compile("[^\\p{L}\\p{N}]+");
    private static final Pattern CONTROLES = Pattern.compile("[\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}]");
    private static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");

    static CatalogoRegulatorio carregar(InputStream dados, InputStream manifesto) throws IOException {
        byte[] hashManifesto = manifesto.readNBytes(67);
        if (hashManifesto.length > 66) {
            throw new IllegalArgumentException("Manifesto do catálogo inválido.");
        }
        return carregar(dados, new String(hashManifesto, StandardCharsets.US_ASCII).strip());
    }

    static CatalogoRegulatorio carregar(InputStream dados, String esperado) throws IOException {
        byte[] bytes = dados.readNBytes(TAMANHO_MAXIMO + 1);
        if (bytes.length > TAMANHO_MAXIMO || !SHA256.matcher(esperado).matches() || !sha256(bytes).equals(esperado)) {
            throw new IllegalArgumentException("Tamanho ou SHA-256 do catálogo inválido.");
        }

        String conteudo = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        List<String> linhas = conteudo.lines().toList();
        if (linhas.size() < 2 || !CABECALHO.equals(linhas.getFirst())) {
            throw new IllegalArgumentException("Cabeçalho inválido ou catálogo vazio.");
        }
        var ids = new HashSet<String>();
        var evidencias = new ArrayList<Evidencia>();
        for (int i = 1; i < linhas.size(); i++) {
            try {
                Evidencia evidencia = evidencia(linhas.get(i));
                if (!ids.add(evidencia.id())) {
                    throw new IllegalArgumentException("ID duplicado.");
                }
                evidencias.add(evidencia);
            } catch (IllegalArgumentException | DateTimeException falha) {
                throw new IllegalArgumentException("Evidência inválida na linha " + (i + 1) + ".", falha);
            }
        }
        return new CatalogoRegulatorio(esperado, List.copyOf(evidencias));
    }

    private static Evidencia evidencia(String linha) {
        String[] campos = linha.split("\t", -1);
        if (campos.length != 14 || Arrays.stream(campos).anyMatch(c -> c.isBlank() || CONTROLES.matcher(c).find())
                || !campos[0].matches("[a-z0-9-]+")
                || !(campos[10].equals("-") || SHA256.matcher(campos[10]).matches())) {
            throw new IllegalArgumentException("Formato da ficha inválido.");
        }
        URI url = URI.create(campos[11]);
        if (!"https".equals(url.getScheme()) || url.getHost() == null || !ORIGENS.contains(url.getHost())
                || url.getRawUserInfo() != null || url.getPort() != -1 || url.getRawPath().isEmpty()) {
            throw new IllegalArgumentException("Origem da ficha inválida.");
        }
        LocalDate captura = LocalDate.parse(campos[5]);
        LocalDate inicio = dataOpcional(campos[6]);
        LocalDate fim = dataOpcional(campos[7]);
        if (fim != null && (inicio == null || fim.isBefore(inicio))) {
            throw new IllegalArgumentException("Intervalo de vigência inválido.");
        }
        LocalDate coberturaDesde = dataOpcional(campos[8]);
        LocalDate coberturaAte = dataOpcional(campos[9]);
        if ((coberturaDesde == null) != (coberturaAte == null)
                || (coberturaDesde != null && (coberturaAte.isBefore(coberturaDesde) || coberturaAte.isAfter(captura)
                || (inicio != null && coberturaDesde.isBefore(inicio)) || (fim != null && coberturaAte.isAfter(fim))))) {
            throw new IllegalArgumentException("Intervalo de cobertura inválido.");
        }
        return new Evidencia(campos[0], Tipo.valueOf(campos[1]), campos[2], campos[3], campos[4], captura, inicio,
                fim, coberturaDesde, coberturaAte, campos[10], url, campos[12], campos[13]);
    }

    List<Evidencia> buscar(String consulta) {
        if (consulta.length() > 500 || CONTROLES.matcher(consulta).find()) {
            throw new IllegalArgumentException("Consulta inválida. Use até 500 caracteres em uma linha.");
        }
        Set<String> termos = termos(consulta);
        if (termos.isEmpty()) {
            throw new IllegalArgumentException("Informe termos de busca.");
        }
        record Correspondencia(Evidencia evidencia, int pontos) { }
        return evidencias.stream()
                .filter(e -> termos(e.documento() + " " + e.localizador() + " " + e.nota()).containsAll(termos))
                .map(e -> new Correspondencia(e, (int) termos(e.localizador()).stream().filter(termos::contains).count()))
                .sorted(Comparator.comparingInt(Correspondencia::pontos).reversed()
                        .thenComparing(c -> c.evidencia().id()))
                .map(Correspondencia::evidencia)
                .toList();
    }

    private static Set<String> termos(String texto) {
        String normalizado = Normalizer.normalize(texto.toLowerCase(Locale.ROOT), Normalizer.Form.NFD);
        return SEPARADORES.splitAsStream(MARCAS.matcher(normalizado).replaceAll(""))
                .filter(t -> !t.isEmpty() && !TERMOS_COMUNS.contains(t))
                .collect(Collectors.toSet());
    }

    private static LocalDate dataOpcional(String campo) {
        return campo.equals("-") ? null : LocalDate.parse(campo);
    }

    static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException falha) {
            throw new IllegalStateException(falha);
        }
    }

    enum Tipo { LEI, NORMA, CONVENCAO, MANUAL }

    record Evidencia(String id, Tipo tipo, String orgao, String documento, String edicao, LocalDate consultadoEm,
                     LocalDate vigenteDesde, LocalDate vigenteAte, LocalDate coberturaDesde, LocalDate coberturaAte,
                     String sha256Fonte, URI url, String localizador, String nota) {
        boolean cobre(LocalDate data) {
            return coberturaDesde != null && !data.isBefore(coberturaDesde) && !data.isAfter(coberturaAte);
        }
    }
}
