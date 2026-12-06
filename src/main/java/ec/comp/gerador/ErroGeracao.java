package ec.comp.gerador;

import ec.comp.ast.Posicao;

/**
 * Erro de geração: o programa é válido em Colombe, mas usa algo que o gerador
 * não consegue traduzir para Python. Como o sintático, PARA no primeiro problema.
 */
public class ErroGeracao extends RuntimeException {
    private static final long serialVersionUID = 1L;

    private final transient Posicao pos;

    public ErroGeracao(Posicao pos, String mensagem) {
        super(mensagem);
        this.pos = pos;
    }

    public Posicao getPos() {
        return pos;
    }

    @Override
    public String toString() {
        return "Erro de geração [linha " + pos.linha() + ", coluna " + pos.coluna() + "]: " + getMessage();
    }
}
