package ec.comp.semantico;

import ec.comp.ast.Posicao;

/** Erro semântico: o programa segue a gramática, mas não faz sentido (nome não declarado, tipo errado...). */
public record ErroSemantico(Posicao pos, String mensagem) {

    @Override
    public String toString() {
        return "Erro semântico [linha " + pos.linha() + ", coluna " + pos.coluna() + "]: " + mensagem;
    }
}
