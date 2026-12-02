# Doc Manager

Aplicativo JavaFX para Windows que preenche modelos Word `.doc` ou `.docx` com dados de planilhas `.xls` ou `.xlsx`.

## Abrir pelo PowerShell

No Windows x64, cole este comando no PowerShell.

```powershell
irm https://raw.githubusercontent.com/carlos-curbani/doc-manager/0b36d8edd3cfe24b23de7c1af818c1c8d733d412/executar.ps1 | iex
```

Se você estiver no CMD e tiver o Windows PowerShell, pode rodar a mesma versão com este comando.

```cmd
powershell -NoProfile -Command "irm https://raw.githubusercontent.com/carlos-curbani/doc-manager/0b36d8edd3cfe24b23de7c1af818c1c8d733d412/executar.ps1 | iex"
```

Na primeira execução, o comando baixa o ZIP da versão 0.5.0, verifica o SHA-256 e extrai o aplicativo em `%LOCALAPPDATA%\DocManager\0.5.0`. Nas próximas execuções, usa a cópia já extraída. O comando abre o aplicativo na sua conta do Windows, sem precisar de administrador.

## Como abrir o CMD ou o PowerShell

1. Pressione **Win + R** para abrir a janela **Executar**.
2. Digite `cmd` para abrir o Prompt de Comando, ou `powershell` para abrir o Windows PowerShell. Para abrir o PowerShell 7, se estiver instalado, digite `pwsh`.
3. Pressione **Enter**. Cole o comando na janela que abrir e pressione **Enter** novamente.

## Abrir pelo CMD sem PowerShell

Se o PowerShell estiver indisponível, cole esta linha no **CMD**.

```cmd
curl.exe -fsSL "https://github.com/carlos-curbani/doc-manager/releases/download/v0.5.0/DocManager-0.5.0.cmd" -o "%TEMP%\DocManager-0.5.0.cmd" && call "%TEMP%\DocManager-0.5.0.cmd"
```

O comando usa `curl.exe`, `certutil.exe` e `tar.exe` para baixar, verificar e extrair o ZIP. Se o Windows não tiver esses utilitários, siga os passos de download manual abaixo.

## Baixar a versão portátil

1. Baixe o [ZIP portátil para Windows x64](https://github.com/carlos-curbani/doc-manager/releases/download/v0.5.0/DocManager-Windows-x64.zip) e extraia todo o conteúdo.
2. Abra a pasta `DocManager` extraída e execute `DocManager.exe`.
3. Selecione a planilha, o modelo Word e a pasta de destino.
4. Confira as correspondências no painel **Variáveis**.
5. Digite o padrão de nome e escolha **Word** ou **PDF** em **Formato de saída**. A saída Word usa a extensão do modelo.
6. Em **Prévia do lote**, confira os documentos e marque as linhas que deseja gerar. O botão **Gerar** mostra quantos documentos serão criados.

O pacote inclui o Java e o LibreOffice usado para exportar PDF. Mantenha a estrutura da pasta extraída. Os dois formatos são gerados localmente, sem instalação.

## Preparar a planilha e o modelo

Na primeira aba da planilha, comece os cabeçalhos em A1. Cada cabeçalho é o nome de uma variável, como `nome-funcionario`. Preencha uma linha por documento a partir da linha 2.

| nome-funcionario | setor |
| --- | --- |
| joão da silva | Produção |
| Ana Souza | Compras |

Use `[nome-funcionario]` e `[setor]` nos parágrafos ou nas tabelas do corpo do modelo Word. O padrão `escala5por2-[nome-funcionario]` produz arquivos como `escala5por2-joão da silva.doc`. Se o nome já existir na pasta, a cópia recebe um sufixo como ` (2)`.

Formate o marcador no Word como deseja que o valor inserido apareça. O texto inserido herda a fonte, o tamanho e o estilo do primeiro caractere do marcador. Para manter a fonte no PDF, ela precisa estar disponível no computador que gera o arquivo.

O painel **Variáveis** mostra quantas variáveis e registros foram lidos na primeira aba do Excel, quantas ocorrências há no Word e a situação de cada variável. A contagem de registros exclui o cabeçalho e as linhas vazias.

Selecione uma variável e use **Copiar**, **Adicionar no começo** ou **Adicionar no final**. As mesmas ações aparecem ao clicar na linha com o botão direito. Você pode usar no nome qualquer variável que tenha uma coluna no Excel, inclusive as marcadas como **Só no Excel**. O exemplo na aba **Configuração** usa a primeira linha preenchida. Use **Atualizar** se editar os arquivos enquanto o aplicativo estiver aberto.

Na **Prévia do lote**, clicar numa linha abre o documento preenchido e a caixa da linha define se ela será gerada. A caixa do cabeçalho marca ou desmarca o lote inteiro. O nome previsto considera os arquivos já presentes na pasta de destino. Use **Ampliar** para ver a página maior.

O aplicativo utiliza os valores salvos de fórmulas. Recalcule e salve a planilha no Excel ou no LibreOffice quando alterar as fórmulas. Em modelos `.docx`, a substituição também funciona em cabeçalhos e rodapés. Nos arquivos `.doc` do Word 97–2003, use os marcadores no corpo do documento.

Datas com o formato padrão do Excel saem como `dd/mm/aaaa`, por exemplo `01/01/2026`. Para definir outro formato, personalize a célula no Excel. Datas armazenadas como texto são copiadas como estão.

## Desenvolver e empacotar

Use o JDK 25 para Windows x64 e aponte `JAVA_HOME` para a pasta do JDK. O Maven Wrapper baixa o Maven e as dependências na primeira execução.

```powershell
.\mvnw.cmd test
.\mvnw.cmd javafx:run
powershell -NoProfile -ExecutionPolicy Bypass -File .\empacotar-portavel.ps1
```

O script gera `target\DocManager-Windows-x64.zip` usando o `jpackage`. Ele copia a distribuição x64 do LibreOffice de `C:\Program Files\LibreOffice`. Se ela estiver em outro caminho, passe `-LibreOfficeHome 'C:\caminho\LibreOffice'`. Para testar PDF no modo de desenvolvimento, a variável `DOC_MANAGER_LIBREOFFICE` aponta para esse mesmo diretório.
