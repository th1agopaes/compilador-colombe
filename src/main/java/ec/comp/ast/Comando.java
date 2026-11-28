package ec.comp.ast;

import java.util.List;

/** comando = comando_identificador | comando_incremento | comando_se | ... ; */
public sealed interface Comando {
    Posicao pos();

    record Atribuicao(Posicao pos, Expressao.Variavel alvo, Expressao valor) implements Comando {}

    /** x++, x--, ++x, --x usados como comando: pré ou pós dá o mesmo efeito */
    record Incremento(Posicao pos, String operador, Expressao.Variavel alvo) implements Comando {}

    /** chamada de módulo usada como comando: exibir(aluno) */
    record Chamada(Posicao pos, Expressao.Chamada chamada) implements Comando {}

    /** senao fica vazio quando não há "senao" */
    record Se(Posicao pos, Expressao condicao, List<Comando> entao, List<Comando> senao) implements Comando {}

    record Enquanto(Posicao pos, Expressao condicao, List<Comando> corpo) implements Comando {}

    record Repita(Posicao pos, List<Comando> corpo, Expressao condicao) implements Comando {}

    /** passo é null quando omitido */
    record Para(Posicao pos, Expressao.Variavel controle, Expressao de, Expressao ate,
                Expressao passo, List<Comando> corpo) implements Comando {}

    record Leia(Posicao pos, Expressao.Variavel alvo) implements Comando {}

    record Escreve(Posicao pos, List<Expressao> valores) implements Comando {}

    record Retorna(Posicao pos, Expressao valor) implements Comando {}
}
