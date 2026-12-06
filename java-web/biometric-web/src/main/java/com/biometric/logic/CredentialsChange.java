package com.biometric.logic;

public class CredentialsChange extends Request
{
    private final String adminEmployeeId;
    private final String adminPassword;
    private final String field1;
    private final String field2;
    private final CredentialsChangeType changeRequested;
    private String firstName, lastName, email, employeeId;

    // Retains the existing constructor for password, employee ID, and name changes.
    public CredentialsChange(String adminEmployeeId, String adminPassword,
            String field1, String field2, CredentialsChangeType request)
	{
        super(adminEmployeeId, adminPassword);
        this.adminEmployeeId = adminEmployeeId;
        this.adminPassword = adminPassword;
        this.field1 = field1;
        this.field2 = field2;
		changeRequested = request;
    }

    // Adding an employee needs all required users-table fields, rather than a login/password pair.
    public CredentialsChange(String adminEmployeeId, String adminPassword,
            String firstName, String lastName, String email, String employeeId)
    {
        this(adminEmployeeId, adminPassword, null, null, CredentialsChangeType.NEW_USER);
        this.firstName = firstName;
        this.lastName = lastName;
        this.email = email;
        this.employeeId = employeeId;
	}

    @Override
	public String Execute()
	{
        if (changeRequested == null || changeRequested == CredentialsChangeType.INVALID_ADMIN_CERT)
			return "Invalid Request Type!";
        if (GlobalFlags.users == null || GlobalFlags.passwords == null)
            return "Error database services are not initialized!";

		try
		{
            // Check on execution, not form construction, so database work stays off the UI thread.
            // Request.validate() remains a prototype for information/lock requests; writes use this check.
            if (!GlobalFlags.passwords.verifyEmployeePassword(adminEmployeeId, adminPassword))
                return "Invalid Admin Credentials! Use an active administrator employee ID and password.";

            switch (changeRequested)
			{
				case NEW_USER:
                    GlobalFlags.users.addUser(firstName, lastName, email, employeeId);
                    return "User added successfully! No permissions or face enrollment have been assigned.";
				case PASSWORD_UPDATE:
                    GlobalFlags.passwords.changePassword(adminEmployeeId, field1, field2);
                    return "Password updated successfully! Use your new administrator password on the next request.";
				case USERNAME_UPDATE:
                    GlobalFlags.users.updateUserID(field1, field2);
                    return "Successful Update!";
				case NAME_UPDATE:
                    GlobalFlags.users.updateUser(field1, field2);
                    return "Successful Update!";
				default:
					return "Invalid Request Type!";
			}
		}
        catch (IllegalArgumentException error)
	{
            return "Error: " + error.getMessage();
	}
	}
}
