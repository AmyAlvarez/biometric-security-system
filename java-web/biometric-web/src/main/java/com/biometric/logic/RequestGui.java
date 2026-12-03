package com.biometric.logic;

import com.biometric.biometric_web.LogAccessPasswordService;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.concurrent.ExecutionException;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;

/** Desktop form for the existing Request classes. No database logic lives here. */
public class RequestGui extends JFrame
{
    private static final Logger LOGGER = Logger.getLogger(RequestGui.class.getName());
    // Each choice carries its own label and the form it needs.
    private enum Operation
    {
        LOGS("View logs", "information"),
        USERS("View users", "information"),
        LOCKS("View lock status", "information"),
        NEW_USER("Add user", "new-user"),
        PASSWORD("Change password", "credentials"),
        USERNAME("Change employee ID", "credentials"),
        NAME("Change employee name", "credentials"),
        NEW_LOCK("Add lock", "lock");

        final String label;
        final String form;

        Operation(String label, String form)
        {
            this.label = label;
            this.form = form;
        }

        @Override
        public String toString() { return label; }
    }

    private final JTextField adminUsername = new JTextField(18);
    private final JPasswordField adminPassword = new JPasswordField(18);
    private final JComboBox<Operation> operation = new JComboBox<>(Operation.values());
    private final JLabel firstLabel = new JLabel();
    private final JLabel secondLabel = new JLabel();
    // Password fields are also used for usernames, with masking disabled for those operations.
    private final JPasswordField firstValue = new JPasswordField(18);
    private final JPasswordField secondValue = new JPasswordField(18);
    private final char passwordEcho = firstValue.getEchoChar();
    private final JTextField newFirstName = new JTextField(18);
    private final JTextField newLastName = new JTextField(18);
    private final JTextField newEmail = new JTextField(18);
    private final JTextField newEmployeeId = new JTextField(18);
    private final JLabel confirmLabel = new JLabel("Confirm new password");
    private final JPasswordField confirmPassword = new JPasswordField(18);
    private final JTextField lockPin = new JTextField(18);
    private final JTextField interfaceNumber = new JTextField(18);
    private final JTextField securityLevel = new JTextField(18);
    private final JPanel forms = new JPanel(new CardLayout());
    private final JTextArea requestHelp = message("");
    private final JTextArea results = new JTextArea();
    private final JLabel status = new JLabel("Select a request.");
    private final JButton execute = new JButton("Execute request");

    public RequestGui()
    {
        super("Request Console");
        // Closing this window must not stop the web server or Python bridge.
        setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        setMinimumSize(new Dimension(850, 650));

        JPanel root = new JPanel(new BorderLayout(16, 16));
        root.setBorder(BorderFactory.createEmptyBorder(18, 18, 18, 18));
        setContentPane(root);

        JPanel heading = new JPanel(new BorderLayout(0, 8));
        JLabel title = new JLabel("Admin Requests Panel");
        title.setFont(title.getFont().deriveFont(Font.BOLD, 23f));
        heading.add(title, BorderLayout.NORTH);
        JTextArea notice = message("Employee changes require an active administrator's employee ID "
            + "and verification password. New employees start without permissions or face enrollment. "
            + "Read and lock requests still use prototype authentication.");
        heading.add(notice, BorderLayout.CENTER);
        root.add(heading, BorderLayout.NORTH);

        JPanel left = new JPanel(new BorderLayout(0, 12));
        JPanel credentials = form("Administrator");
        row(credentials, 0, new JLabel("Admin employee ID"), adminUsername);
        row(credentials, 1, new JLabel("Admin password"), adminPassword);
        left.add(credentials, BorderLayout.NORTH);

        JPanel request = new JPanel(new BorderLayout(0, 12));
        JPanel selector = form("Request type");
        row(selector, 0, new JLabel("Request"), operation);
        request.add(selector, BorderLayout.NORTH);

        JPanel information = new JPanel(new BorderLayout());
        information.setBorder(BorderFactory.createTitledBorder("Request inputs"));
        information.add(message("Administrator credentials needed."),
            BorderLayout.NORTH);
        forms.add(information, "information");
        JPanel changes = form("Credential inputs");
        row(changes, 0, firstLabel, firstValue);
        row(changes, 1, secondLabel, secondValue);
        row(changes, 2, confirmLabel, confirmPassword);
        forms.add(changes, "credentials");
        JPanel newUser = form("New employee");
        row(newUser, 0, new JLabel("First name"), newFirstName);
        row(newUser, 1, new JLabel("Last name"), newLastName);
        row(newUser, 2, new JLabel("Email"), newEmail);
        row(newUser, 3, new JLabel("Employee ID"), newEmployeeId);
        forms.add(newUser, "new-user");
        JPanel locks = form("New lock");
        row(locks, 0, new JLabel("Pin number"), lockPin);
        row(locks, 1, new JLabel("Interface number"), interfaceNumber);
        row(locks, 2, new JLabel("Security level"), securityLevel);
        forms.add(locks, "lock");
        request.add(forms, BorderLayout.CENTER);
        request.add(requestHelp, BorderLayout.SOUTH);
        left.add(request, BorderLayout.CENTER);
        left.add(execute, BorderLayout.SOUTH);

        JPanel output = new JPanel(new BorderLayout(0, 8));
        output.setBorder(BorderFactory.createTitledBorder("Information and request results"));
        results.setEditable(false);
        results.setLineWrap(true);
        results.setWrapStyleWord(true);
        results.setMargin(new Insets(10, 10, 10, 10));
        results.setText("Select a request, fill in its fields, and click Execute request.\n\n");
            // + "Responses below come from the existing Java request classes. "
            // + "A returned success message does not verify a database or hardware change.");
        output.add(new JScrollPane(results), BorderLayout.CENTER);
        JButton clear = new JButton("Clear results");
        clear.addActionListener(event -> results.setText(""));
        output.add(clear, BorderLayout.SOUTH);

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left, output);
        split.setResizeWeight(0.48);
        split.setDividerLocation(440);
        root.add(split, BorderLayout.CENTER);
        root.add(status, BorderLayout.SOUTH);
        operation.addActionListener(event -> selectOperation());
        execute.addActionListener(event -> executeRequest());
        getRootPane().setDefaultButton(execute);
        selectOperation();
        setSize(1050, 740);
        setLocationRelativeTo(null);
    }

    private static JPanel form(String title)
    {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setBorder(BorderFactory.createTitledBorder(title));
        return panel;
    }

    private static void row(JPanel panel, int index, JLabel label, java.awt.Component input)
    {
        GridBagConstraints constraints = new GridBagConstraints();
        constraints.gridy = index;
        constraints.gridx = 0;
        constraints.anchor = GridBagConstraints.WEST;
        constraints.insets = new Insets(8, 8, 8, 8);
        panel.add(label, constraints);
        constraints.gridx = 1;
        constraints.weightx = 1;
        constraints.fill = GridBagConstraints.HORIZONTAL;
        panel.add(input, constraints);
    }

    private static JTextArea message(String text)
    {
        JTextArea area = new JTextArea(text);
        area.setEditable(false);
        area.setFocusable(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setOpaque(false);
        area.setFont(new JLabel().getFont());
        area.setColumns(30);
        return area;
    }

    private void selectOperation()
    {
        Operation selected = (Operation) operation.getSelectedItem();
        firstValue.setText("");
        secondValue.setText("");
        boolean nameChange = selected == Operation.NAME;
        boolean idChange = selected == Operation.USERNAME;
        boolean passwordChange = selected == Operation.PASSWORD;
        firstValue.setEchoChar(passwordChange ? passwordEcho : (char) 0);
        secondValue.setEchoChar(nameChange || idChange ? (char) 0 : passwordEcho);
        firstLabel.setText(nameChange ? "Current full name" : idChange ? "Current employee ID"
            : passwordChange ? "Old password" : "New username");
        secondLabel.setText(nameChange ? "New full name" : idChange ? "New employee ID"
            : "New password");
        ((CardLayout) forms.getLayout()).show(forms, selected.form);
        confirmPassword.setText("");
        confirmLabel.setVisible(passwordChange);
        confirmPassword.setVisible(passwordChange);
        forms.revalidate();
        forms.repaint();
        if (selected == Operation.NEW_USER)
            requestHelp.setText("Creates an active employee with no access permissions or face enrollment. "
                + "Employee ID and email must be unique. Enter real administrator credentials above.");
        else if (passwordChange)
            requestHelp.setText("Changes the verification password for the administrator employee ID above. "
                + "Enter the current password and a different new password of at least 12 characters "
                + "(at most 72 UTF-8 bytes). This is not a MySQL password change.");
        else if (selected == Operation.NEW_LOCK)
            requestHelp.setText("Use an existing camera interface (numbered from 0) in this process. "
                + "Pins 1-4 are currently supported and shared across interfaces. "
                + "Choose the security level for this lock.");
        else if (nameChange)
            requestHelp.setText("Enter the employee's current full name and a new first and last name. "
                + "The backend rejects missing or ambiguous matches. This changes the database.");
        else if (idChange)
            requestHelp.setText("Use the employee ID, rather than the internal user ID. "
                + "IDs allow 1-20 letters, digits, underscores, or hyphens. This changes the database.");
        else
            requestHelp.setText("This request reads from the configured database. "
                + "Logs returns up to 100 recent entries. Lock states are reported values.");
        status.setText("Ready — Request Selected: " + selected.label + ".");
    }

    // Capture and validate inputs on Swing's UI thread before starting background work.
    private Request buildRequest(Operation selected)
    {
        String username = required(adminUsername.getText().trim(), "Admin employee ID");
        String password = secret(adminPassword, "Admin password");
        switch (selected)
        {
            case LOGS: return new InformationRequest(username, password, InfoType.LOG);
            case USERS: return new InformationRequest(username, password, InfoType.USERS);
            case LOCKS: return new InformationRequest(username, password, InfoType.LOCKS_STATUS);
            case NEW_USER:
                return new CredentialsChange(username, password,
                    required(newFirstName.getText().trim(), "First name"),
                    required(newLastName.getText().trim(), "Last name"),
                    required(newEmail.getText().trim(), "Email"),
                    required(newEmployeeId.getText().trim(), "Employee ID"));
            case PASSWORD:
                String newPassword = secret(secondValue, "New password");
                LogAccessPasswordService.validateNewPassword(newPassword);
                if (!newPassword.equals(secret(confirmPassword, "Confirm new password")))
                    throw new IllegalArgumentException("New passwords must match.");
                return new CredentialsChange(username, password,
                    secret(firstValue, "Current password"), newPassword,
                    CredentialsChangeType.PASSWORD_UPDATE);
            case USERNAME:
                return new CredentialsChange(username, password,
                    employeeId(firstValue, "Current employee ID"),
                    employeeId(secondValue, "New employee ID"),
                    CredentialsChangeType.USERNAME_UPDATE);
            case NAME:
                return new CredentialsChange(username, password,
                    secret(firstValue, "Current full name").trim(),
                    secret(secondValue, "New full name").trim(),
                    CredentialsChangeType.NAME_UPDATE);
            case NEW_LOCK:
                int pin = nonnegative(lockPin, "Pin number");
                int index = nonnegative(interfaceNumber, "Interface number");
                int level = nonnegative(securityLevel, "Security level");
                synchronized (GlobalFlags.class)
                {
                    if (index >= GlobalFlags.interfaces.size())
                        throw new IllegalArgumentException("Interface " + index + " does not exist. "
                            + "Have the Python bridge create an interface in this Java process first.");
                    if (GlobalFlags.availableInterfacePins == null
                        || !GlobalFlags.availableInterfacePins.contains(pin))
                        throw new IllegalArgumentException("That pin is unavailable. Available pins: "
                            + GlobalFlags.availableInterfacePins);
                }
                return new NewLockRequest(username, password, pin, index, level);
            default: throw new IllegalArgumentException("Select a request type.");
        }
    }

    private static String required(String value, String name)
    {
        if (value.isBlank()) throw new IllegalArgumentException(name + " is required.");
        return value;
    }

    private static String secret(JPasswordField field, String name)
    {
        char[] characters = field.getPassword();
        try { return required(new String(characters), name); }
        finally { Arrays.fill(characters, '\0'); }
    }

    private static String employeeId(JPasswordField field, String name)
    {
        String value = secret(field, name).trim();
        if (!value.matches("[A-Za-z0-9_-]{1,20}"))
            throw new IllegalArgumentException(name + " must contain 1-20 letters, digits, "
                + "underscores, or hyphens.");
        return value;
    }

    private static int nonnegative(JTextField field, String name)
    {
        try
        {
            int value = Integer.parseInt(field.getText().trim());
            if (value < 0) throw new NumberFormatException();
            return value;
        }
        catch (NumberFormatException exception)
        {
            throw new IllegalArgumentException(name + " must be a whole number of 0 or greater.");
        }
    }

    private void executeRequest()
    {
        Operation selected = (Operation) operation.getSelectedItem();
        final Request request;
        try { request = buildRequest(selected); }
        catch (IllegalArgumentException exception)
        {
            status.setText("Check the request inputs.");
            JOptionPane.showMessageDialog(this, exception.getMessage(), "Check inputs",
                JOptionPane.WARNING_MESSAGE);
            return;
        }

        if (selected == Operation.NEW_USER || selected == Operation.PASSWORD
                || selected == Operation.USERNAME || selected == Operation.NAME)
        {
            int choice = JOptionPane.showConfirmDialog(this,
                "Apply this change to the configured database?",
                selected.label, JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE);
            if (choice != JOptionPane.OK_OPTION) return;
        }

        execute.setEnabled(false);
        operation.setEnabled(false);
        adminPassword.setText("");
        firstValue.setText("");
        secondValue.setText("");
        confirmPassword.setText("");
        status.setText("Running — " + selected.label + "…");

        // Backend work must not freeze the window while it runs.
        new SwingWorker<String, Void>()
        {
            @Override
            protected String doInBackground() { return request.Execute(); }

            @Override
            protected void done()
            {
                try
                {
                    String response = get();
                    results.append("\n\n" + selected.label + "\nBackend response:\n" + response);
                    if (selected == Operation.NEW_LOCK)
                        results.append("\nLock states may be saved to the database; "
                            + "physical operation is not verified.");
                    status.setText("Request returned — see the backend response.");
                }
                catch (InterruptedException exception)
                {
                    Thread.currentThread().interrupt();
                    status.setText("Request interrupted.");
                }
                catch (ExecutionException exception)
                {
                    // Keep technical details in the server terminal, away from the form inputs.
                    LOGGER.log(Level.WARNING, "GUI request failed: " + selected.label,
                        exception.getCause());
                    results.append("\n\n" + selected.label + " failed. "
                        + failureMessage(exception.getCause()));
                    status.setText("Request failed — see results.");
                }
                finally
                {
                    execute.setEnabled(true);
                    operation.setEnabled(true);
                    results.setCaretPosition(results.getDocument().getLength());
                }
            }
        }.execute();
    }

    private static String failureMessage(Throwable failure)
    {
        for (Throwable cause = failure; cause != null; cause = cause.getCause())
        {
            if (cause instanceof SQLException
                || cause.getClass().getSimpleName().contains("Jdbc")
                || cause.getClass().getSimpleName().contains("DataAccess"))
                return "The database request has failed. Check the database connection, credentials, "
                    + "schema, and any conflicting employee IDs. See the server terminal for details.";
        }
        return "Check the server terminal and interface state ("
            + failure.getClass().getSimpleName() + ").";
    }

    // Open after ControlMain initializes services; share its camera/interface list.
    public static void open()
    {
        if (GlobalFlags.users == null || GlobalFlags.accessLogs == null || GlobalFlags.lockStates == null
                || GlobalFlags.passwords == null)
            throw new IllegalStateException("Start the application through ControlMain with --gui.");
        SwingUtilities.invokeLater(() -> new RequestGui().setVisible(true));
    }

}
