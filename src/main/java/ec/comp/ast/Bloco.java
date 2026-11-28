package ec.comp.ast;

import java.util.List;

/** bloco = { declaracao_variavel } , { comando } ; (corpo do inicio...fim e dos módulos) */
public record Bloco(List<Declaracao.Variavel> variaveis, List<Comando> comandos) {}
