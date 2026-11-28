package ec.comp.ast;

/** O tipo como foi ESCRITO no código. O semântico confere se ele existe e faz sentido. */
public sealed interface TipoDeclarado {
    Posicao pos();

    /** int, real, logico, caractere, cadeia (e vazio, no retorno de módulo) */
    record Primitivo(Posicao pos, String nome) implements TipoDeclarado {}

    /** nome de um registro, ex.: Aluno */
    record Registro(Posicao pos, String nome) implements TipoDeclarado {}

    /** vetor[tamanho] de base */
    record Vetor(Posicao pos, Tamanho tamanho, TipoDeclarado base) implements TipoDeclarado {}

    /** matriz[linhas][colunas] de base */
    record Matriz(Posicao pos, Tamanho linhas, Tamanho colunas, TipoDeclarado base) implements TipoDeclarado {}

    /** tamanho = literal_inteiro | identificador ; literal = true quando é número */
    record Tamanho(Posicao pos, String texto, boolean literal) {}
}
