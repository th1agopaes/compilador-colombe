package ec.comp.semantico;

import java.util.List;

import ec.comp.ast.Posicao;

/** O que a tabela de símbolos guarda para cada nome declarado. */
public sealed interface Simbolo {
    String nome();

    /** onde foi declarado (para mensagens como "já foi declarado na linha N") */
    Posicao pos();

    record Variavel(String nome, Posicao pos, Tipo tipo) implements Simbolo {}

    /** valor = valor inteiro conhecido na compilação (usado em tamanhos), ou null se não der para saber */
    record Constante(String nome, Posicao pos, Tipo tipo, Integer valor) implements Simbolo {}

    record Registro(String nome, Posicao pos, Tipo.Registro tipo) implements Simbolo {}

    record Modulo(String nome, Posicao pos, List<Parametro> parametros, Tipo retorno) implements Simbolo {}

    /** parâmetro de módulo já com o tipo conferido */
    record Parametro(String nome, Posicao pos, Tipo tipo, boolean ref) {}

    /** "uma variável", "um módulo"... para as mensagens de erro */
    default String categoria() {
        return switch (this) {
            case Variavel v -> "uma variável";
            case Constante c -> "uma constante";
            case Registro r -> "um registro";
            case Modulo m -> "um módulo";
        };
    }
}
