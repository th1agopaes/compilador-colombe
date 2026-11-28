package ec.comp.analisador;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Collectors;

import org.junit.Test;

import ec.comp.ast.Comando;
import ec.comp.ast.Declaracao;
import ec.comp.ast.Expressao;
import ec.comp.ast.Programa;
import ec.comp.ast.TipoDeclarado;

/**
 * Testes da AST: confere a FORMA da árvore que o sintático devolve.
 * A precedência e a associatividade aparecem em quem fica embaixo de quem.
 */
public class ArvoreSintaticaTest {

    // ---------- auxiliares ----------

    private static Programa arvore(String codigo) {
        return new AnalisadorSintatico(new AnalisadorLexico(codigo).analisarTudo()).parsePrograma();
    }

    /** Analisa "var x: int = <expressao>" e devolve a árvore da expressão. */
    private static Expressao expressao(String expressao) {
        Programa p = arvore("programa T\nvar x: int = " + expressao + "\ninicio\nfim\n");
        return ((Declaracao.Variavel) p.globais().get(0)).valorInicial();
    }

    /** Escreve a expressão com parênteses em volta de cada operação: a + b * 2 -> (+ a (* b 2)) */
    private static String forma(Expressao e) {
        return switch (e) {
            case Expressao.Literal l -> l.texto();
            case Expressao.Variavel v -> v.nome() + v.seletores().stream()
                    .map(s -> switch (s) {
                        case Expressao.Seletor.Indice i -> "[" + forma(i.indice()) + "]";
                        case Expressao.Seletor.Campo c -> "." + c.nome();
                    })
                    .collect(Collectors.joining());
            case Expressao.Chamada c -> c.nome() + c.argumentos().stream()
                    .map(ArvoreSintaticaTest::forma)
                    .collect(Collectors.joining(", ", "(", ")"));
            case Expressao.Binaria b -> "(" + b.operador() + " " + forma(b.esquerda()) + " " + forma(b.direita()) + ")";
            case Expressao.Unaria u -> "(" + u.operador() + " " + forma(u.operando()) + ")";
            case Expressao.Incremento i -> i.prefixo()
                    ? "(" + i.operador() + forma(i.alvo()) + ")"
                    : "(" + forma(i.alvo()) + i.operador() + ")";
        };
    }

    // ---------- expressões ----------

    @Test
    public void precedenciaFicaNaFormaDaArvore() {
        assertEquals("(+ a (* b 2))", forma(expressao("a + b * 2")));
        assertEquals("(* (+ a b) 2)", forma(expressao("(a + b) * 2")));
        assertEquals("(ou (e a b) c)", forma(expressao("a e b ou c")));
        assertEquals("(== (nao a) b)", forma(expressao("nao a == b")));
    }

    @Test
    public void associatividade() {
        assertEquals("(- (- a b) c)", forma(expressao("a - b - c")));   // à esquerda
        assertEquals("(^ 2 (^ 3 2))", forma(expressao("2 ^ 3 ^ 2")));   // à direita
        assertEquals("(^ (- 2) 2)", forma(expressao("-2 ^ 2")));        // decisão 1 da especificação
    }

    @Test
    public void variaveisChamadasEIncrementos() {
        assertEquals("turma[(+ i 1)].notas[0]", forma(expressao("turma[i + 1].notas[0]")));
        assertEquals("somar(a, (* b 2))", forma(expressao("somar(a, b * 2)")));
        assertEquals("(+ (x++) (++x))", forma(expressao("x++ + ++x")));
    }

    // ---------- declarações e comandos ----------

    @Test
    public void programaExemploViraArvoreCompleta() throws IOException {
        Programa p = arvore(Files.readString(Path.of("exemplos", "registro-alunos.cb"), StandardCharsets.UTF_8));

        assertEquals("RegistroAlunos", p.nome());
        assertEquals(7, p.globais().size());           // 2 const, 1 registro, 1 var, 3 módulos
        assertEquals(2, p.principal().variaveis().size());

        Declaracao.Modulo atualizar = (Declaracao.Modulo) p.globais().get(5);
        assertEquals("atualizarMedia", atualizar.nome());
        Declaracao.Parametro aluno = atualizar.parametros().get(0);   // ref aluno: Aluno
        assertTrue(aluno.ref());
        // record pattern (Java 21): testa o tipo E desmonta o record numa linha só
        assertTrue(aluno.tipo() instanceof TipoDeclarado.Registro(var pos, var nome) && nome.equals("Aluno"));
        assertTrue(atualizar.retorno() instanceof TipoDeclarado.Primitivo(var pos, var nome) && nome.equals("vazio"));
    }

    @Test
    public void comandosEstruturadosGuardamSeusCorpos() {
        Programa p = arvore("""
                programa T
                inicio
                se x > 0 entao
                  x = 1
                  y = 2
                fimse
                para i de 1 ate 10 faca
                  escreve(i)
                fimpara
                fim
                """);
        Comando.Se se = (Comando.Se) p.principal().comandos().get(0);
        assertEquals("(> x 0)", forma(se.condicao()));
        assertEquals(2, se.entao().size());
        assertTrue(se.senao().isEmpty());

        Comando.Para para = (Comando.Para) p.principal().comandos().get(1);
        assertEquals("i", para.controle().nome());
        assertNull(para.passo());
        assertEquals(1, para.corpo().size());
        assertEquals(7, para.pos().linha());          // a posição vai para as mensagens do semântico
    }
}
