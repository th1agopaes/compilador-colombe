package ec.comp.ast;

import java.util.List;

import ec.comp.model.TipoToken;

/** Tudo que produz um valor. Parênteses não viram nó: a forma da árvore já guarda a ordem. */
public sealed interface Expressao {
    Posicao pos();

    /** tipoToken diz qual literal é (LITERAL_INTEIRO, LITERAL_REAL, ...; verdadeiro/falso vêm como PALAVRA_RESERVADA) */
    record Literal(Posicao pos, TipoToken tipoToken, String texto) implements Expressao {}

    /** variavel = identificador , { seletor } ;  ex.: turma[i].nome */
    record Variavel(Posicao pos, String nome, List<Seletor> seletores) implements Expressao {}

    record Chamada(Posicao pos, String nome, List<Expressao> argumentos) implements Expressao {}

    /** a + b, x == y, p e q ... (pos = posição do operador) */
    record Binaria(Posicao pos, String operador, Expressao esquerda, Expressao direita) implements Expressao {}

    /** nao x, -x */
    record Unaria(Posicao pos, String operador, Expressao operando) implements Expressao {}

    /** ++x / --x (prefixo = true) ou x++ / x-- (prefixo = false) */
    record Incremento(Posicao pos, String operador, boolean prefixo, Variavel alvo) implements Expressao {}

    /** seletor = "[" , expressao , "]" | "." , identificador ; */
    sealed interface Seletor {
        Posicao pos();

        record Indice(Posicao pos, Expressao indice) implements Seletor {}

        record Campo(Posicao pos, String nome) implements Seletor {}
    }
}
