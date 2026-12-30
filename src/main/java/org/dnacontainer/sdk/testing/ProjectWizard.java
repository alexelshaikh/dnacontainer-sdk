package org.dnacontainer.sdk.testing;

import org.dnacontainer.sdk.Descriptor;
import org.dnacontainer.sdk.testing.ProjectTemplates.Starter;

import javax.lang.model.SourceVersion;
import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Locale;
import java.util.Set;

/** Creates an editable Maven project from one SDK example, in the desktop wizard or from the CLI. */
public final class ProjectWizard {
    private static final String HELP = """
            Open the desktop wizard with java -jar sdk.jar init
            Create a project directly with java -jar sdk.jar init --category ENCODER --directory MyEncoder
            Choose ENCODER, ECC, OPTIMISATION or CONSTRAINT and a new directory.
            Optional settings
              --class MyEncoder --package org.example --name "My encoder"
              --id org.example.my-encoder --version 1.0.0 --authors "My name" --license Apache-2.0
            Leaving authors or license blank allows private previews.
            """;
    private static final Set<String> OPTIONS = Set.of("category", "directory", "name", "id", "package", "class",
            "version", "authors", "license");
    private static final Set<String> RESERVED_TYPES = Set.of("java", "var", "record", "yield", "sealed", "permits",
            "String", "Integer", "StringBuilder", "Test", "Object", "Override", "IllegalArgumentException",
            "AssertionError", "Ordered", "List", "Map", "Set", "ArrayList", "HexFormat", "IntSupplier",
            "MessageDigest", "NoSuchAlgorithmException", "Iterable", "AlgorithmPlugin", "Descriptor", "Category",
            "FileEncoderPlugin", "OrderedFrameCodec", "DnaConstraintPlugin", "Parameter", "ErrorCorrectionPlugin",
            "DnaOptimisationPlugin", "Reversible");

    private ProjectWizard() {}

    /**
     * Create a project with the desktop wizard or command-line options.
     * @param args no arguments for the desktop wizard, {@code --help} or flag and value pairs
     */
    public static void main(String[] args) {
        try {
            if (args.length == 1 && args[0].equals("--help")) {
                System.out.print(HELP);
            } else if (args.length == 0) {
                if (GraphicsEnvironment.isHeadless())
                    throw new IllegalArgumentException("The desktop wizard needs a display.\n" + HELP);
                SwingUtilities.invokeLater(ProjectWizard::show);
            } else {
                Path path = create(args);
                System.out.println("Project created. Open " + path.resolve("pom.xml") + " in IntelliJ IDEA.");
                System.out.println("See " + path.resolve("README.md") + " for tests and export.");
            }
        } catch (IOException | RuntimeException failure) {
            System.err.println("Project creation stopped. " + failure.getMessage());
            System.exit(1);
        }
    }

    static Path create(String... args) throws IOException {
        var values = new HashMap<String, String>();
        for (int i = 0; i < args.length; i += 2) {
            String key = args[i].startsWith("--") ? args[i].substring(2) : "";
            if (!OPTIONS.contains(key) || i + 1 == args.length || args[i + 1].startsWith("--")
                    || values.putIfAbsent(key, args[i + 1].strip()) != null)
                throw new IllegalArgumentException("Use each --option once with its value. See init --help.");
        }
        Starter starter;
        try {
            starter = Starter.valueOf(values.getOrDefault("category", "").toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException invalid) {
            throw new IllegalArgumentException("Choose --category ENCODER, ECC, OPTIMISATION or CONSTRAINT.");
        }
        String dir = values.getOrDefault("directory", "");
        if (dir.isBlank()) throw new IllegalArgumentException("Specify a new project folder with --directory.");
        String type = values.getOrDefault("class", starter.suggestedClass);
        String pkg = values.getOrDefault("package", "org.example");
        String full = pkg + "." + type;
        if (full.length() > 160 || !full.matches("(?:[a-zA-Z_][a-zA-Z_0-9]*\\.)+[a-zA-Z_][a-zA-Z_0-9]*")
                || !SourceVersion.isName(full, SourceVersion.RELEASE_17) || type.contains(".")
                || full.startsWith("java.") || full.startsWith("org.dnacontainer.sdk.")
                || RESERVED_TYPES.contains(type))
            throw new IllegalArgumentException("Choose a valid Java package and class, e.g. org.example and MyEncoder.");
        String id = values.getOrDefault("id", suggestedId(type));
        if (!Descriptor.validId(id))
            throw new IllegalArgumentException("Use a lowercase algorithm ID such as org.example.my-encoder (3–64 characters).");
        String version = values.getOrDefault("version", "1.0.0");
        if (!Descriptor.validVersion(version))
            throw new IllegalArgumentException("Use a three-part version such as 1.0.0.");
        String name = values.getOrDefault("name", suggestedName(type));
        String authors = values.getOrDefault("authors", "");
        String license = values.getOrDefault("license", "");
        if (name.isBlank() || !line(name, 80)) throw new IllegalArgumentException("Enter a name of up to 80 characters.");
        if (!line(authors, 200) || !line(license, 100))
            throw new IllegalArgumentException("Use one line each for authors (up to 200 characters) and license (up to 100).");
        ExportSafety.metadata("name", name);
        ExportSafety.metadata("authors", authors);
        ExportSafety.metadata("license", license);
        return ProjectTemplates.create(Path.of(dir), starter, name, id, pkg, type, version, authors, license);
    }

    private static boolean line(String text, int limit) {
        return text.length() <= limit && text.codePoints().noneMatch(c -> Character.isISOControl(c)
                || Character.getType(c) == Character.SURROGATE || c == 0x2028 || c == 0x2029);
    }

    private static String suggestedName(String type) {
        return type.replaceAll("([a-z0-9])([A-Z])", "$1 $2").replace('_', ' ');
    }

    private static String suggestedId(String type) {
        return "org.example." + suggestedName(type).replace(' ', '-').toLowerCase(Locale.ROOT);
    }

    private static void show() {
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (ReflectiveOperationException | UnsupportedLookAndFeelException ignored) {
            // The platform-neutral look and feel is available on every desktop JDK.
        }
        var frame = new JFrame("DNAContainer SDK");
        frame.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        var form = new JPanel(new GridBagLayout());
        form.setBorder(BorderFactory.createEmptyBorder(15, 20, 15, 20));
        var category = new JComboBox<>(Starter.values());
        var name = new JTextField();
        var id = new JTextField();
        var type = new JTextField();
        var pkg = new JTextField("org.example");
        var version = new JTextField("1.0.0");
        var authors = new JTextField();
        var license = new JTextField();
        var directory = new JTextField(32);
        var browse = new JButton("Browse…");
        var location = new JPanel(new BorderLayout(6, 0));
        location.add(directory, BorderLayout.CENTER);
        location.add(browse, BorderLayout.EAST);
        var title = new JLabel("Create an algorithm");
        title.setFont(title.getFont().deriveFont(Font.BOLD, 21f));
        add(form, 0, null, title);
        add(form, 1, null, new JLabel("Start with a working example, a test and an IntelliJ export action."));
        add(form, 2, "Category", category);
        add(form, 3, "Entry class", type);
        add(form, 4, "Java package", pkg);
        add(form, 5, "Display name", name);
        add(form, 6, "Algorithm ID", id);
        add(form, 7, "Version", version);
        add(form, 8, "New project folder", location);
        add(form, 9, null, new JSeparator());
        add(form, 10, null, new JLabel("Optional for previews. Complete both fields before submitting."));
        add(form, 11, "Authors", authors);
        add(form, 12, "License", license);
        var buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        var cancel = new JButton("Cancel");
        var create = new JButton("Create project");
        buttons.add(cancel);
        buttons.add(create);
        add(form, 13, null, buttons);
        frame.setContentPane(form);
        frame.getRootPane().setDefaultButton(create);
        var home = Path.of(System.getProperty("user.home"), "IdeaProjects");
        // Keep suggestions in sync until the author replaces any of them explicitly.
        type.getDocument().addDocumentListener(new DocumentListener() {
            private String prior = "";
            @Override public void insertUpdate(DocumentEvent event) { suggest(); }
            @Override public void removeUpdate(DocumentEvent event) { suggest(); }
            @Override public void changedUpdate(DocumentEvent event) { suggest(); }
            private void suggest() {
                String next = type.getText();
                if (!next.matches("[a-zA-Z_][a-zA-Z_0-9]*")) return;
                if (name.getText().isBlank() || name.getText().equals(suggestedName(prior))) name.setText(suggestedName(next));
                if (id.getText().isBlank() || id.getText().equals(suggestedId(prior))) id.setText(suggestedId(next));
                if (directory.getText().isBlank() || directory.getText().equals(home.resolve(prior).toString()))
                    directory.setText(home.resolve(next).toString());
                prior = next;
            }
        });
        type.setText(Starter.ENCODER.suggestedClass);
        category.addActionListener(event -> {
            String next = ((Starter) category.getSelectedItem()).suggestedClass;
            String prior = type.getText();
            for (Starter example : Starter.values()) {
                if (prior.isBlank() || prior.equals(example.suggestedClass)) {
                    type.setText(next);
                    break;
                }
            }
        });
        browse.addActionListener(event -> {
            if (!type.getText().matches("[a-zA-Z_][a-zA-Z_0-9]*")) {
                JOptionPane.showMessageDialog(frame, "Enter a Java class name first.");
                type.requestFocusInWindow();
                return;
            }
            var chooser = new JFileChooser();
            chooser.setDialogTitle("Choose the parent folder for the new project");
            chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            if (chooser.showOpenDialog(frame) == JFileChooser.APPROVE_OPTION)
                directory.setText(chooser.getSelectedFile().toPath().resolve(type.getText()).toString());
        });
        cancel.addActionListener(event -> frame.dispose());
        create.addActionListener(event -> {
            try {
                Path result = create("--category", ((Starter) category.getSelectedItem()).name(), "--name", name.getText(),
                        "--id", id.getText(), "--package", pkg.getText(), "--class", type.getText(),
                        "--version", version.getText(), "--authors", authors.getText(), "--license", license.getText(),
                        "--directory", directory.getText());
                JOptionPane.showMessageDialog(frame, "Open this Maven project in IntelliJ IDEA.\n\n"
                        + result.resolve("pom.xml") + "\n\nRun Export " + type.getText().strip() + " to create submission.json.",
                        "Project created", JOptionPane.INFORMATION_MESSAGE);
                frame.dispose();
            } catch (IOException | RuntimeException error) {
                JOptionPane.showMessageDialog(frame, "Could not create the project.\n" + error.getMessage(),
                        "Check project settings", JOptionPane.WARNING_MESSAGE);
            }
        });
        frame.pack();
        frame.setMinimumSize(frame.getSize());
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);
    }

    private static void add(JPanel panel, int row, String label, JComponent field) {
        var c = new GridBagConstraints();
        c.gridy = row;
        c.gridx = 0;
        c.insets = new Insets(5, 5, 5, 5);
        c.anchor = GridBagConstraints.LINE_START;
        if (label != null) {
            var caption = new JLabel(label);
            caption.setLabelFor(field);
            panel.add(caption, c);
            c.gridx++;
        } else c.gridwidth = 2;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.weightx = 1;
        panel.add(field, c);
    }
}
