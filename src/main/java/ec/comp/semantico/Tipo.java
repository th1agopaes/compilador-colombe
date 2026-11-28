package ec.comp.semantico;

import java.util.Map;

/**
 * Tipo de um valor, calculado pelo semântico.
 * (O TipoDeclarado da AST é só o que foi escrito; este é o tipo conferido.)
 */
public sealed interface Tipo {

    enum Primitivo implements Tipo {
        INT, REAL, LOGICO, CARACTERE, CADEIA, VAZIO,
        /** tipo de algo que já deu erro: quem recebe ERRO não gera nova mensagem (evita erros em cascata) */
        ERRO;

        @Override
        public String toString() {
            return name().toLowerCase();
        }
    }

    record Vetor(int tamanho, Tipo base) implements Tipo {
        @Override
        public String toString() {
            return "vetor[" + tamanho + "] de " + base;
        }
    }

    record Matriz(int linhas, int colunas, Tipo base) implements Tipo {
        @Override
        public String toString() {
            return "matriz[" + linhas + "][" + colunas + "] de " + base;
        }
    }

    /** campos na ordem em que foram declarados (LinkedHashMap) */
    record Registro(String nome, Map<String, Tipo> campos) implements Tipo {
        @Override
        public String toString() {
            return nome;
        }
    }
}
