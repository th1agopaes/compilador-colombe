package ec.comp.gerador;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.junit.Test;

import ec.comp.analisador.AnalisadorLexico;
import ec.comp.analisador.AnalisadorSemantico;
import ec.comp.analisador.AnalisadorSintatico;

/**
 * Testes do gerador: (1) o Python gerado contém as linhas esperadas;
 * (2) o Python gerado RODA e imprime o mesmo que o programa Colombe faria.
 */
public class GeradorPythonTest {

    // ---------- 1. auxiliares ----------

    /** Léxico + sintático + semântico (sem erros) + gerador. */
    private static String python(String codigo) {
        var ast = new AnalisadorSintatico(new AnalisadorLexico(codigo).analisarTudo()).parsePrograma();
        var semantico = new AnalisadorSemantico();
        assertEquals("o programa de teste deveria ser válido", List.of(), semantico.analisar(ast));
        return new GeradorPython(semantico.getTipos()).gerar(ast);
    }

    /** Programa com estas declarações globais e este bloco principal. */
    private static String programa(String globais, String principal) {
        return "programa Teste\n" + globais + "inicio\n" + principal + "fim\n";
    }

    /** Roda o Python gerado com python3 e devolve o que ele imprimiu. Pula o teste se não houver python3. */
    private static String executar(String python) throws IOException, InterruptedException {
        Path arquivo = Files.createTempFile("colombe", ".py");
        Files.writeString(arquivo, python, StandardCharsets.UTF_8);
        Process processo;
        try {
            processo = new ProcessBuilder("python3", arquivo.toString()).redirectErrorStream(true).start();
        } catch (IOException semPython) {
            assumeTrue("python3 não encontrado: teste de execução pulado", false);
            return null;
        }
        assertTrue("python3 demorou demais", processo.waitFor(10, TimeUnit.SECONDS));
        String saida = new String(processo.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertEquals("o Python gerado falhou:\n" + saida, 0, processo.exitValue());
        return saida;
    }

    // ---------- 2. declarações ----------

    @Test
    public void constanteRegistroEVetor() {
        String py = python(programa("""
                const N: int = 3
                registro Ponto
                	x: int
                fim
                var v: vetor[N] de Ponto
                """, ""));
        assertTrue(py.contains("N = 3\n"));
        assertTrue(py.contains("class Ponto:\n    def __init__(self):\n        self.x = 0\n"));
        assertTrue(py.contains("v = [Ponto() for _ in range(N)]\n"));
    }

    @Test
    public void moduloAlteraGlobalComDeclaracaoGlobal() {
        String py = python(programa("""
                var total: int
                modulo soma(): vazio
                	total++
                fim
                """, "soma()\n"));
        assertTrue(py.contains("def soma():\n    global total\n    total += 1\n"));
    }

    // ---------- 3. comandos ----------

    @Test
    public void paraIncluiOValorFinal() {
        String py = python(programa("", "var i: int\npara i de 1 ate 10 faca\nescreve(i)\nfimpara\n"));
        assertTrue(py.contains("for i in range(1, 11):"));
    }

    @Test
    public void blocoVazioGeraPass() {
        String py = python(programa("", "se verdadeiro entao\nfimse\n"));
        assertTrue(py.contains("if True:\n        pass\n"));
    }

    @Test
    public void nomeQueEhPalavraDoPythonGanhaSublinhado() {
        String py = python(programa("var lambda: int\n", "lambda = 1\n"));
        assertTrue(py.contains("lambda_ = 1"));
    }

    // ---------- 4. expressões ----------

    @Test
    public void operadoresEParenteses() {
        String py = python(programa("var x: int\nvar ok: logico\n", """
                x = 7 div 2 + 7 mod 2
                x = -2 ^ 2
                ok = (x > 1) xou nao (x < 5)
                """));
        assertTrue(py.contains("x = 7 // 2 + 7 % 2"));
        assertTrue(py.contains("x = (-2) ** 2"));          // na Colombe, -2^2 = (-2)^2
        assertTrue(py.contains("ok = (x > 1) != (not x < 5)"));
    }

    @Test
    public void chamadaComRefPrimitivoEmExpressaoEhErroDeGeracao() {
        String codigo = programa("""
                modulo f(ref a: int): int
                	retorna a
                fim
                """, "var x: int\nvar y: int\ny = f(x) + 1\n");
        var ast = new AnalisadorSintatico(new AnalisadorLexico(codigo).analisarTudo()).parsePrograma();
        var semantico = new AnalisadorSemantico();
        semantico.analisar(ast);
        assertThrows(ErroGeracao.class, () -> new GeradorPython(semantico.getTipos()).gerar(ast));
    }

    // ---------- 5. execução de verdade ----------

    @Test
    public void refPrimitivoECopiaDeRegistro() throws Exception {
        String saida = executar(python(programa("""
                registro Ponto
                	x: int
                fim
                modulo troca(ref a: int, ref b: int): vazio
                	var t: int = a
                	a = b
                	b = t
                fim
                """, """
                var a: int = 1
                var b: int = 2
                var p: Ponto
                var q: Ponto
                troca(a, b)
                p.x = 1
                q = p
                q.x = 2
                escreve(a, " ", b, " ", p.x, " ", q.x, " ", a < b)
                """)));
        assertEquals("2 1 1 2 falso", saida);
    }

    @Test
    public void programaExemploRodaEmPython() throws Exception {
        String codigo = Files.readString(Path.of("exemplos", "registro-alunos.cb"), StandardCharsets.UTF_8);
        String saida = executar(python(codigo));
        assertTrue(saida.contains("Média: 8.166666666666666"));
        assertTrue(saida.endsWith("(Global): 9\n"));
    }
}
