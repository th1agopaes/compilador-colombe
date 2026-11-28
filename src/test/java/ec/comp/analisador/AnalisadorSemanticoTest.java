package ec.comp.analisador;

import static org.junit.Assert.assertEquals;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.Test;

/**
 * Testes do analisador semântico: cada teste é um programa curto e a lista
 * EXATA de erros esperados ("linha: mensagem"). Lista vazia = programa válido.
 */
public class AnalisadorSemanticoTest {

    // ---------- auxiliares ----------

    /** Léxico + sintático + semântico; devolve os erros como "linha: mensagem". */
    private static List<String> erros(String codigo) {
        var ast = new AnalisadorSintatico(new AnalisadorLexico(codigo).analisarTudo()).parsePrograma();
        return new AnalisadorSemantico().analisar(ast).stream()
                .map(e -> e.pos().linha() + ": " + e.mensagem())
                .toList();
    }

    /** Monta um programa com estas declarações globais e um bloco principal vazio. */
    private static String comGlobais(String declaracoes) {
        return "programa Teste\n" + declaracoes + "inicio\nfim\n";
    }

    // ---------- programa exemplo ----------

    @Test
    public void programaExemploNaoTemErrosSemanticos() throws IOException {
        String codigo = Files.readString(Path.of("exemplos", "registro-alunos.cb"), StandardCharsets.UTF_8);
        assertEquals(List.of(), erros(codigo));
    }

    // ---------- escopos e redeclaração ----------

    @Test
    public void rejeitaNomeRepetidoNoMesmoEscopo() {
        assertEquals(List.of("3: 'x' já foi declarado na linha 2"), erros(comGlobais("""
                var x: int
                var x: real
                """)));
    }

    @Test
    public void rejeitaParametroRepetidoELocalComNomeDeParametro() {
        assertEquals(List.of("2: 'a' já foi declarado na linha 2", "3: 'b' já foi declarado na linha 2"),
                erros(comGlobais("""
                        modulo f(a: int, a: int, b: real): vazio
                            var b: int
                        fim
                        """)));
    }

    @Test
    public void aceitaMesmoNomeEmEscoposDiferentes() {
        assertEquals(List.of(), erros("""
                programa Teste
                var x: int
                modulo f(x: real): vazio
                    var y: int
                fim
                modulo g(): vazio
                    var y: cadeia
                fim
                inicio
                    var x: logico
                fim
                """));
    }

    @Test
    public void rejeitaNomeIgualAoDoPrograma() {
        assertEquals(List.of("2: 'Teste' tem o mesmo nome do programa"), erros(comGlobais("var Teste: int\n")));
    }

    // ---------- registros e tipos ----------

    @Test
    public void rejeitaCampoRepetido() {
        assertEquals(List.of("4: campo 'nome' repetido no registro 'Aluno'"), erros(comGlobais("""
                registro Aluno
                    nome: cadeia
                    nome: cadeia
                fim
                """)));
    }

    @Test
    public void rejeitaTipoNaoDeclaradoOuQueNaoERegistro() {
        assertEquals(List.of("2: tipo 'Aluno' não declarado", "4: 'n' é uma variável, não um registro"),
                erros(comGlobais("""
                        var a: Aluno
                        var n: int
                        var b: vetor[3] de n
                        """)));
    }

    @Test
    public void registroPrecisaSerDeclaradoAntesDoUso() {
        assertEquals(List.of("2: tipo 'Aluno' não declarado"), erros(comGlobais("""
                var a: Aluno
                registro Aluno
                    nome: cadeia
                fim
                """)));
    }

    // ---------- tamanhos de vetor e matriz ----------

    @Test
    public void aceitaTamanhoLiteralOuConstanteInteira() {
        assertEquals(List.of(), erros(comGlobais("""
                const N: int = 3
                const M: int = N
                var v: vetor[N] de real
                var t: matriz[M][2] de caractere
                """)));
    }

    @Test
    public void rejeitaTamanhoInvalido() {
        assertEquals(List.of(
                "5: o tamanho precisa ser maior que zero (encontrado 0)",
                "6: o tamanho precisa ser maior que zero (encontrado -2)",
                "7: a constante 'PI' é real; o tamanho precisa ser int",
                "8: o tamanho precisa ser uma constante, e 'n' é uma variável",
                "9: 'K' não declarado"),
                erros(comGlobais("""
                        const NEG: int = -2
                        const PI: real = 3.14
                        var n: int = 3
                        var v1: vetor[0] de int
                        var v2: vetor[NEG] de int
                        var v3: vetor[PI] de int
                        var v4: vetor[n] de int
                        var m1: matriz[2][K] de int
                        """)));
    }
}
