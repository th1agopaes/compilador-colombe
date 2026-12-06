package ec.comp;

import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.Map;
import java.util.Scanner;
import java.util.List;

import ec.comp.analisador.AnalisadorLexico;
import ec.comp.analisador.AnalisadorSemantico;
import ec.comp.analisador.AnalisadorSintatico;
import ec.comp.ast.Programa;
import ec.comp.model.ErroLexico;
import ec.comp.model.ErroSintatico;
import ec.comp.model.TipoToken;
import ec.comp.model.Token;
import ec.comp.semantico.AvisoSemantico;
import ec.comp.semantico.ErroSemantico;
import ec.comp.ast.Expressao;
import ec.comp.gerador.ErroGeracao;
import ec.comp.gerador.GeradorPython;
import ec.comp.semantico.Tipo;

/**
 *  * Programa principal do compilador Colombe: léxico -> sintático -> semântico -> gerador
 *
 * Duas formas de informar o arquivo:
 *   1. Linha de comando:   java -jar colombe.jar programa.cb
 *   2. Sem argumento:      java -jar colombe.jar
 *                          -> o programa pergunta o nome do arquivo.
 *
 * Código de saída: 0 = sem erros | 1 = erros léxicos | 2 = erro de uso/arquivo
 *                  | 3 = erro sintático | 4 = erros semânticos | 5 = erro de geração
 **/
public final class App {

    static final int SAIDA_OK = 0;
    static final int SAIDA_ERRO_LEXICO = 1;
    static final int SAIDA_ERRO_USO = 2;
    static final int SAIDA_ERRO_SINTATICO = 3;
    static final int SAIDA_ERRO_SEMANTICO = 4;
    static final int SAIDA_ERRO_GERACAO = 5;

    // Para onde o programa escreve. No main são o console; nos testes,
    // são trocados por buffers em memória para conferir a saída.
    private final InputStream in;
    private final PrintStream out;
    private final PrintStream err;

    App(InputStream in, PrintStream out, PrintStream err) {
        this.in = in;
        this.out = out;
        this.err = err;
    }

    public static void main(String[] args) {
        int codigo = new App(System.in, System.out, System.err).executar(args);
        System.exit(codigo);
    }

    /** Toda a lógica do programa. Retorna o código de saída (em vez de chamar System.exit). */
    int executar(String[] args) {
        if (args.length > 0 && (args[0].equals("-h") || args[0].equals("--help"))) {
            mostrarUso();
            return SAIDA_OK;
        }
        if (args.length > 1) {
            err.println("Informe apenas UM arquivo.");
            mostrarUso();
            return SAIDA_ERRO_USO;
        }

        // args[0] existe? usa a linha de comando. Senão, pergunta ao usuário.
        Path arquivo = (args.length == 1) ? validarArquivo(args[0]) : solicitarArquivo();
        if (arquivo == null) {
            return SAIDA_ERRO_USO;
        }

        String codigo;
        try {
            codigo = lerArquivo(arquivo);
        } catch (IOException e) {
            err.println("Não foi possível ler o arquivo: " + e.getMessage());
            return SAIDA_ERRO_USO;
        }

        List<Token> tokens = analisarLexico(arquivo, codigo);
        if (tokens == null) {
            return SAIDA_ERRO_LEXICO;
        }
        Programa programa = analisarSintatico(tokens);
        if (programa == null) {
            return SAIDA_ERRO_SINTATICO;
        }
        Map<Expressao, Tipo> tipos = analisarSemantico(programa);
        if (tipos == null) {
            return SAIDA_ERRO_SEMANTICO;
        }
        return gerarCodigo(arquivo, programa, tipos) ? SAIDA_OK : SAIDA_ERRO_GERACAO;
    }

    /** Executa o léxico e imprime tokens, resumo e erros. Retorna os tokens, ou null se houve erro. */
        /** Executa o léxico e imprime tokens, resumo e erros. Retorna os tokens, ou null se houve erro. */
    private List<Token> analisarLexico(Path arquivo, String codigo) {          // <- nome e retorno
        AnalisadorLexico lexico = new AnalisadorLexico(codigo);
        Map<TipoToken, Integer> contagem = new EnumMap<>(TipoToken.class);

        out.println("==============================================================");
        out.println(" Compilador Colombe");
        out.println(" Arquivo: " + arquivo);
        out.println("==============================================================");
        out.println(" LIN:COL   TOKEN");

        List<Token> tokens = lexico.analisarTudo();       // o último token é sempre o FIM   // <- novo
        for (Token token : tokens.subList(0, tokens.size() - 1)) {                         // <- novo
            out.printf("%4d:%-4d  %s%n", token.getLinha(), token.getColuna(), token);
            contagem.merge(token.getTipoToken(), 1, Integer::sum);
        }

        int total = contagem.values().stream().mapToInt(Integer::intValue).sum();
        out.println("--------------------------------------------------------------");
        out.println(" Resumo: " + total + " tokens");
        for (Map.Entry<TipoToken, Integer> e : contagem.entrySet()) {
            out.printf("   %-18s %5d%n", e.getKey(), e.getValue());
        }
        out.println("--------------------------------------------------------------");

        if (!lexico.temErros()) {
            out.println(" Análise léxica concluída sem erros.");
            return tokens;                                                       // <- era true
        }

        out.println(" " + lexico.getErros().size() + " erro(s) léxico(s) encontrado(s):");
        for (ErroLexico erro : lexico.getErros()) {
            out.println("   " + erro);
        }
        return null;                                                             // <- era false
    }

    /** Executa o sintático sobre os tokens. Retorna true se o programa segue a gramática. */
    /** Executa o sintático sobre os tokens. Devolve a AST, ou null se houve erro. */
    private Programa analisarSintatico(List<Token> tokens) {
        try {
            Programa programa = new AnalisadorSintatico(tokens).parsePrograma();
            out.println(" Análise sintática concluída sem erros.");
            return programa;
        } catch (ErroSintatico erro) {
            out.println(" " + erro);
            return null;
        }
    }

    /** Executa o semântico e imprime avisos e erros. Devolve o tipo de cada expressão, ou null se houve erro. */
    private Map<Expressao, Tipo> analisarSemantico(Programa programa) {
        AnalisadorSemantico semantico = new AnalisadorSemantico();
        List<ErroSemantico> erros = semantico.analisar(programa);
        for (AvisoSemantico aviso : semantico.getAvisos()) {
            out.println(" " + aviso);
        }
        if (erros.isEmpty()) {
            out.println(" Análise semântica concluída sem erros.");
            return semantico.getTipos();
        }
        out.println(" " + erros.size() + " erro(s) semântico(s) encontrado(s):");
        for (ErroSemantico erro : erros) {
            out.println("   " + erro);
        }
        return null;
    }

    /** Gera o Python, mostra no console e salva ao lado do .cb (prog.cb -> prog.py). */
    private boolean gerarCodigo(Path arquivo, Programa programa, Map<Expressao, Tipo> tipos) {
        String python;
        try {
            python = new GeradorPython(tipos).gerar(programa);
        } catch (ErroGeracao erro) {
            out.println(" " + erro);
            return false;
        }
        out.println("==============================================================");
        out.println(" Código Python gerado");
        out.println("==============================================================");
        out.print(python);
        out.println("==============================================================");

        String nome = arquivo.getFileName().toString().replaceFirst("\\.cb$", "") + ".py";
        Path destino = arquivo.resolveSibling(nome);
        try {
            Files.writeString(destino, python, StandardCharsets.UTF_8);
            out.println(" Código salvo em: " + destino);
            return true;
        } catch (IOException e) {
            err.println("Não foi possível salvar o código gerado: " + e.getMessage());
            return false;
        }
    }

    /** Pergunta o nome do arquivo até receber um válido (ou o usuário digitar "sair"). */
    private Path solicitarArquivo() {
        Scanner teclado = new Scanner(in, Charset.defaultCharset());
        while (true) {
            out.print("Informe o nome do arquivo a ser analisado (ou 'sair'): ");
            out.flush();
            if (!teclado.hasNextLine()) {
                return null; // entrada fechada (Ctrl+Z / Ctrl+D)
            }
            String nome = teclado.nextLine().trim();
            if (nome.equalsIgnoreCase("sair")) {
                return null;
            }
            if (nome.isEmpty()) {
                continue;
            }
            Path arquivo = validarArquivo(nome);
            if (arquivo != null) {
                return arquivo;
            }
        }
    }

    /** Confere se o caminho existe e é um arquivo legível. Retorna null se não for. */
    private Path validarArquivo(String nome) {
        // "Copiar como caminho" do Windows coloca aspas: "C:\...\prog.cb"
        if (nome.length() >= 2 && nome.startsWith("\"") && nome.endsWith("\"")) {
            nome = nome.substring(1, nome.length() - 1);
        }
        try {
            Path arquivo = Path.of(nome);
            if (!Files.exists(arquivo)) {
                err.println("Arquivo não encontrado: " + arquivo.toAbsolutePath());
                return null;
            }
            if (!Files.isRegularFile(arquivo) || !Files.isReadable(arquivo)) {
                err.println("Não é um arquivo legível: " + arquivo.toAbsolutePath());
                return null;
            }
            if (!nome.toLowerCase().endsWith(".cb")) {
                err.println("Aviso: arquivos Colombe costumam ter extensão .cb");
            }
            return arquivo;
        } catch (InvalidPathException e) {
            err.println("Nome de arquivo inválido: " + nome);
            return null;
        }
    }

    /**
     * Lê o arquivo como UTF-8. Se não for UTF-8 válido (arquivo salvo como
     * "ANSI" no Windows), tenta Windows-1252 para não estragar os acentos.
     */
    private String lerArquivo(Path arquivo) throws IOException {
        byte[] bytes = Files.readAllBytes(arquivo);
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
        } catch (CharacterCodingException e) {
            err.println("Aviso: o arquivo não está em UTF-8; lendo como Windows-1252.");
            return new String(bytes, Charset.forName("windows-1252"));
        }
    }

    private void mostrarUso() {
        out.println("Uso:");
        out.println("  java -jar colombe.jar <arquivo.cb>");
        out.println("  java -jar colombe.jar              (pergunta o nome do arquivo)");
    }
}
