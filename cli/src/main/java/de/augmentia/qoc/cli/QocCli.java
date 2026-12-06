package de.augmentia.qoc.cli;

import de.augmentia.qoc.cli.commands.AgentCommand;
import de.augmentia.qoc.cli.commands.ChatCommand;
import de.augmentia.qoc.cli.commands.HealthCommand;
import de.augmentia.qoc.cli.commands.ModelCommand;
import de.augmentia.qoc.cli.commands.RunCommand;
import de.augmentia.qoc.cli.commands.SessionCommand;
import de.augmentia.qoc.cli.config.GlobalOptions;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

@Command(name = "qoc", mixinStandardHelpOptions = true, version = "qoc-cli 1.0.0-SNAPSHOT",
        description = "Command-line client for the QOC engine.",
        subcommands = {HealthCommand.class, SessionCommand.class, RunCommand.class,
                ChatCommand.class, AgentCommand.class, ModelCommand.class})
public class QocCli implements Runnable {

    @Option(names = {"-u", "--url"}, description = "QOC server base URL")
    void rootUrl(String value) {
        GlobalOptions.setRootUrl(value);
    }

    @Option(names = {"-t", "--token"}, description = "Bearer token")
    void rootToken(String value) {
        GlobalOptions.setRootToken(value);
    }

    @Option(names = {"--timeout"}, description = "HTTP timeout in seconds")
    void rootTimeout(int value) {
        GlobalOptions.setRootTimeoutSeconds(value);
    }

    @Option(names = {"--json"}, description = "Shortcut for --format json")
    void rootJson(boolean value) {
        GlobalOptions.setRootJson(value);
    }

    @Option(names = {"--format"}, description = "Output format: auto|text|pretty|plain|json|jsonl|markdown")
    void rootFormat(String value) {
        GlobalOptions.setRootFormat(value);
    }

    @Option(names = {"--thinking"}, description = "Show model reasoning events")
    void rootThinking(boolean value) {
        GlobalOptions.setRootThinking(value);
    }

    @Option(names = {"--tool-input"}, description = "Show tool arguments")
    void rootToolInput(boolean value) {
        GlobalOptions.setRootToolInput(value);
    }

    @Option(names = {"--verbose"}, description = "Show all diagnostic events")
    void rootVerbose(boolean value) {
        GlobalOptions.setRootVerbose(value);
    }

    @Option(names = {"--quiet"}, description = "Print only the final result")
    void rootQuiet(boolean value) {
        GlobalOptions.setRootQuiet(value);
    }

    @Option(names = {"--color"}, description = "Color: auto|always|never")
    void rootColor(String value) {
        GlobalOptions.setRootColor(value);
    }

    @Option(names = {"--no-color"}, description = "Disable ANSI colors")
    void rootNoColor(boolean value) {
        GlobalOptions.setRootNoColor(value);
    }

    @Option(names = {"--max-tool-output"}, description = "Maximum tool result characters")
    void rootMaxToolOutput(int value) {
        GlobalOptions.setRootMaxToolOutput(value);
    }

    @Option(names = {"--full"}, description = "Do not truncate tool results")
    void rootFull(boolean value) {
        GlobalOptions.setRootFull(value);
    }

    @Override
    public void run() {
        System.out.println("Use 'qoc --help' for usage.");
    }

    public static void main(String[] args) {
        int exit = new CommandLine(new QocCli()).execute(args);
        System.exit(exit);
    }
}
