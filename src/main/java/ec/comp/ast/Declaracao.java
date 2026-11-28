package ec.comp.ast;

import java.util.List;

/** Tudo que cria um nome: constante, variável, registro e módulo. */
public sealed interface Declaracao {
    Posicao pos();
    String nome();

    record Constante(Posicao pos, String nome, TipoDeclarado tipo, Expressao valor) implements Declaracao {}

    /** valorInicial é null quando a declaração não tem "= expressao" */
    record Variavel(Posicao pos, String nome, TipoDeclarado tipo, Expressao valorInicial) implements Declaracao {}

    record Registro(Posicao pos, String nome, List<Campo> campos) implements Declaracao {}

    record Modulo(Posicao pos, String nome, List<Parametro> parametros,
                  TipoDeclarado retorno, Bloco corpo) implements Declaracao {}

    /** campo de registro (não é declaração global, por isso não implementa Declaracao) */
    record Campo(Posicao pos, String nome, TipoDeclarado tipo) {}

    /** ref = true: passagem por referência */
    record Parametro(Posicao pos, boolean ref, String nome, TipoDeclarado tipo) {}
}
