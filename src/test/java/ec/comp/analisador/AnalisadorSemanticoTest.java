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

    /** Igual a erros(), mas devolve os AVISOS. */
    private static List<String> avisos(String codigo) {
        var ast = new AnalisadorSintatico(new AnalisadorLexico(codigo).analisarTudo()).parsePrograma();
        var semantico = new AnalisadorSemantico();
        semantico.analisar(ast);
        return semantico.getAvisos().stream()
                .map(a -> a.pos().linha() + ": " + a.mensagem())
                .toList();
    }

    /** Monta um programa com estas declarações globais e um bloco principal vazio. */
    private static String comGlobais(String declaracoes) {
        return "programa Teste\n" + declaracoes + "inicio\nfim\n";
    }

    // ---------- programa exemplo ----------

    @Test
    public void programaExemploNaoTemErrosNemAvisos() throws IOException {
        String codigo = Files.readString(Path.of("exemplos", "registro-alunos.cb"), StandardCharsets.UTF_8);
        assertEquals(List.of(), erros(codigo));
        assertEquals(List.of(), avisos(codigo));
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

        // ---------- nomes em uso ----------

    @Test
    public void rejeitaNomeNaoDeclaradoOuDeCategoriaErrada() {
        assertEquals(List.of(
                "4: 'b' não declarado",
                "5: 'c' não declarado",
                "6: módulo 'f' não declarado",
                "7: 'a' é uma variável, não um módulo"),
                erros("""
                        programa Teste
                        inicio
                        var a: int
                        b = 1
                        a = c + 1
                        f(a)
                        a(1)
                        fim
                        """));
    }

    @Test
    public void naoGeraErrosEmCascata() {
        assertEquals(List.of("4: 'y' não declarado"), erros("""
                programa Teste
                inicio
                var a: int
                a = (y + 1) * 2 / 3 div 4
                fim
                """));
    }

    // ---------- tipos das expressões ----------

    @Test
    public void conferirTiposDosOperadores() {
        assertEquals(List.of(
                "9: tipo incompatível: 'i' é int e o valor é real",
                "10: operador 'div' precisa de int, mas recebeu real e int",
                "12: operador '<' precisa de números ou caracteres, mas recebeu cadeia e cadeia",
                "13: operador 'nao' precisa de logico, mas recebeu int",
                "14: operador '-' precisa de número, mas recebeu cadeia",
                "15: operador 'ou' precisa de logico, mas recebeu int e logico"),
                erros("""
                        programa Teste
                        inicio
                        var i: int
                        var r: real
                        var l: logico
                        var s: cadeia
                        r = i + r * 2
                        r = i / 2
                        i = i / 2
                        i = r div 2
                        l = i < r e s == "a"
                        l = s < "b"
                        l = nao i
                        i = -s
                        l = i ou l
                        fim
                        """));
    }

    @Test
    public void conferirValorInicialEConstantes() {
        assertEquals(List.of(
                "2: tipo incompatível: 'i' é int e o valor é real",
                "5: tipo incompatível: a constante 'PI' é int e o valor é real",
                "7: a constante 'N' não pode ser alterada",
                "8: a constante 'N' não pode ser alterada"),
                erros("""
                        programa Teste
                        var i: int = 3.5
                        var r: real = 3
                        const N: int = 2
                        const PI: int = 3.14
                        inicio
                        N = 3
                        N++
                        fim
                        """));
    }

    @Test
    public void rejeitaDivisaoPorZero() {
        assertEquals(List.of("2: divisão por zero", "3: divisão por zero"), erros(comGlobais("""
                var x: real = 1 / 0
                var y: int = 5 mod 0
                """)));
    }

    // ---------- seletores ----------

    @Test
    public void conferirIndicesECampos() {
        assertEquals(List.of(
                "13: o registro 'Aluno' não tem o campo 'idade'",
                "14: [ ] só pode ser usado em vetor ou matriz, e o valor é int",
                "15: '.nome' só pode ser usado em registro, e o valor é vetor[2] de Aluno",
                "16: o índice precisa ser int, mas é real",
                "17: tipo incompatível: 'turma[...]' é Aluno e o valor é int"),
                erros("""
                        programa Teste
                        registro Aluno
                            nome: cadeia
                            notas: vetor[3] de real
                        fim
                        var turma: vetor[2] de Aluno
                        var m: matriz[2][2] de int
                        var x: int
                        inicio
                        turma[0].nome = "Ana"
                        turma[1].notas[2] = 7.5
                        m[0][1] = 3
                        x = turma[0].idade
                        x = x[0]
                        x = turma.nome
                        x = m[1.5][0]
                        turma[0] = 1
                        fim
                        """));
    }

    // ---------- comandos ----------

    @Test
    public void conferirCondicoesELacos() {
        assertEquals(List.of(
                "6: a condição do se precisa ser logico, mas é int",
                "11: a condição do repita precisa ser logico, mas é int",
                "12: a variável de controle do para precisa ser int, mas é real",
                "14: o fim do para precisa ser int, mas é real",
                "17: operador '++' precisa de variável numérica, mas 's' é cadeia"),
                erros("""
                        programa Teste
                        inicio
                        var i: int
                        var r: real
                        var s: cadeia
                        se i entao
                        fimse
                        enquanto r > 0 faca
                        fimenquanto
                        repita
                        ate i
                        para r de 0 ate 10 faca
                        fimpara
                        para i de 0 ate 2.5 faca
                        fimpara
                        r--
                        s++
                        fim
                        """));
    }

    @Test
    public void leiaEEscreveSoComPrimitivos() {
        assertEquals(List.of(
                "10: leia só lê valores primitivos, e o alvo é P",
                "11: a constante 'K' não pode ser alterada",
                "13: escreve só mostra valores primitivos, e este é vetor[2] de int"),
                erros("""
                        programa Teste
                        registro P
                            x: int
                        fim
                        var p: P
                        var v: vetor[2] de int
                        const K: int = 1
                        inicio
                        leia(p.x)
                        leia(p)
                        leia(K)
                        escreve("x = ", p.x, v[0])
                        escreve(v)
                        fim
                        """));
    }

    // ---------- módulos: chamadas e retorno ----------

    @Test
    public void conferirArgumentosDasChamadas() {
        assertEquals(List.of(
                "13: o módulo 'somar' espera 2 argumento(s), mas recebeu 1",
                "14: o argumento 1 de 'somar' deveria ser int, mas é real",
                "16: o parâmetro 'x' é ref: o argumento precisa ser uma variável",
                "17: a constante 'K' não pode ser passada para o parâmetro ref 'x'",
                "18: o argumento 1 de 'dobrar' deveria ser int, mas é real",
                "19: o módulo 'dobrar' é vazio e não devolve valor"),
                erros("""
                        programa Teste
                        const K: int = 1
                        var total: int
                        modulo somar(a: int, b: real): real
                            retorna a + b
                        fim
                        modulo dobrar(ref x: int): vazio
                            x = x * 2
                        fim
                        inicio
                        var r: real
                        r = somar(1, 2)
                        r = somar(1)
                        r = somar(1.5, 2)
                        dobrar(total)
                        dobrar(5)
                        dobrar(K)
                        dobrar(r)
                        total = dobrar(total)
                        fim
                        """));
    }

    @Test
    public void conferirRetorna() {
        assertEquals(List.of(
                "3: tipo incompatível: o retorno de 'f' é int e o valor é real",
                "5: o módulo 'g' devolve int, mas não tem retorna",
                "9: o módulo 'h' é vazio e não pode retornar valor",
                "18: retorna só pode ser usado dentro de um módulo"),
                erros("""
                        programa Teste
                        modulo f(): int
                            retorna 1.5
                        fim
                        modulo g(): int
                            escreve("sem retorno")
                        fim
                        modulo h(): vazio
                            retorna 1
                        fim
                        modulo fat(n: int): int
                            se n <= 1 entao
                                retorna 1
                            fimse
                            retorna n * fat(n - 1)
                        fim
                        inicio
                        retorna 0
                        fim
                        """));
    }

    // ---------- avisos ----------

    @Test
    public void avisaDeclaradoENuncaUsado() {
        String codigo = """
                programa Teste
                const K: int = 1
                const N: int = 3
                var usada: int
                var esquecida: real
                var v: vetor[N] de int
                modulo nuncaChamado(p: int): vazio
                    var local: int
                fim
                modulo usado(): vazio
                fim
                inicio
                usada = 1
                usado()
                v[0] = usada
                fim
                """;
        assertEquals(List.of(), erros(codigo));    // aviso não é erro: o programa continua válido
        assertEquals(List.of(
                "2: a constante 'K' nunca é usada",
                "5: a variável 'esquecida' nunca é usada",
                "7: o módulo 'nuncaChamado' nunca é chamado",
                "7: a variável 'p' nunca é usada",
                "8: a variável 'local' nunca é usada"),
                avisos(codigo));
    }
}
