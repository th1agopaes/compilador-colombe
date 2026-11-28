package ec.comp.ast;

import ec.comp.model.Token;

/** Linha e coluna de um nó no código-fonte: o semântico usa nas mensagens de erro. */
public record Posicao(int linha, int coluna) {

    public static Posicao de(Token token) {
        return new Posicao(token.getLinha(), token.getColuna());
    }
}
