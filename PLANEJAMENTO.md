# Planejamento do Doc Manager

## Objetivo

Criar um aplicativo JavaFX para Windows que preenche modelos Word `.doc` ou `.docx` com dados de planilhas Excel `.xls` ou `.xlsx`. Cada linha preenchida gera um documento Word ou PDF na pasta selecionada. A versão portátil inclui o Java e é aberta pelo `DocManager.exe`.

## Fluxo de uso

1. Selecionar a planilha `.xls` ou `.xlsx`.
2. Selecionar o modelo Word `.doc` ou `.docx`.
3. Selecionar a pasta de destino.
4. Digitar um padrão de nome, como `escala5por2-[nome-funcionario]`.
5. Conferir os cabeçalhos do Excel e as ocorrências dos marcadores no Word.
6. Escolher a saída em Word ou PDF e conferir os documentos e as linhas marcadas na aba Prévia do lote.
7. Gerar os documentos e consultar o resultado na tela. A saída Word segue a extensão do modelo.

## Como preparar os dados

Na primeira aba, a linha 1 contém os nomes das variáveis. A célula A1 é o primeiro cabeçalho e B1, C1 e as demais colunas podem conter outras variáveis. Cada linha a partir da linha 2 contém os valores de um documento.

| nome-funcionario | setor |
| --- | --- |
| joão da silva | Produção |
| Ana Souza | Compras |

No Word, o texto `O funcionário [nome-funcionario] da empresa solicita...` fica `O funcionário joão da silva da empresa solicita...` para a primeira pessoa. Com o padrão de nome acima, o arquivo gerado é `escala5por2-joão da silva.doc`.

## Regras da primeira versão

- As variáveis do Word e do nome do arquivo usam colchetes. Os cabeçalhos da planilha ficam sem colchetes e aceitam letras, números, hífen, ponto e sublinhado.
- Posicione os marcadores nos parágrafos ou nas tabelas do corpo do modelo Word.
- Linhas vazias são ignoradas. Células vazias de uma linha preenchida substituem a variável por texto vazio.
- Cabeçalhos duplicados e variáveis sem coluna correspondente são informados antes da geração.
- Nomes repetidos recebem um sufixo numérico. Caracteres inválidos em nomes de arquivos do Windows são tratados automaticamente.
- A geração usa HSSF e HWPF do Apache POI. A interface acompanha o progresso da geração.

## Etapas

- [x] Definir o fluxo de uso e o formato da planilha.
- [x] Montar o projeto JavaFX com Maven.
- [x] Implementar a leitura do `.xls`, o preenchimento do `.doc` e os nomes personalizados.
- [x] Implementar a tela de seleção, geração e acompanhamento.
- [x] Validar um lote com acentos, múltiplas variáveis, linhas vazias e nomes repetidos.
- [x] Gerar e abrir o pacote portátil no Windows.
- [x] Mostrar a comparação de variáveis, a inserção no nome e a prévia do primeiro arquivo.
- [x] Gerar DOC ou PDF e incluir o conversor no pacote portátil.
- [x] Conferir a fonte, o tamanho e o estilo do texto inserido em um modelo com formatação mista.
- [x] Adicionar `.xlsx` para planilhas e `.docx` para modelos e saídas Word.
- [x] Usar `dd/mm/aaaa` para a data padrão do Excel e respeitar os formatos personalizados.
- [x] Publicar o ZIP portátil no GitHub Releases e documentar os comandos para baixar, extrair e abrir o aplicativo.
- [x] Mostrar a quantidade de registros lidos e oferecer ações para copiar ou inserir a variável no começo ou no final do nome.
- [ ] Conferir a diagramação com o modelo Word de uso real quando ele estiver disponível.

## Roadmap proposto

Prioridade sugerida para as próximas versões.

- [x] **Prévia e seleção do lote.** Mostrar a linha de origem e o nome previsto de cada arquivo. Permitir marcar quais registros serão gerados e abrir uma amostra preenchida para conferir o conteúdo e a diagramação.
- [ ] **Escolha da aba do Excel.** Selecionar a aba antes de ler os cabeçalhos e calcular os totais. Uma planilha pode reunir dados de vários setores ou meses.
- [ ] **Configurações salvas.** Reutilizar o modelo, a pasta de destino, o formato de saída e o padrão de nome em trabalhos recorrentes, como `Escala 5x2`.
- [ ] **Word e PDF no mesmo lote.** Gerar as duas versões para cada registro usando o mesmo nome base.
- [ ] **Relatório do lote.** Mostrar a linha, o arquivo e o resultado de cada registro. Permitir exportar o relatório e repetir a geração das linhas com falha.

## Validação da versão 0.1.0

O executável extraído de `target\DocManager-Windows-x64.zip` foi aberto no Windows e gerou dois arquivos a partir de uma planilha de exemplo. Os documentos foram reabertos no LibreOffice para conferir os textos preenchidos. Os testes automatizados também verificam o tratamento de nomes duplicados, células vazias, fórmulas salvas e marcadores em tabelas.
