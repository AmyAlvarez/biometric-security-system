package com.biometric.logic;

public class CredentialsChange extends Request
{
    private final String field1;
    private final String field2;
    private final CredentialsChangeType changeRequested;
    private String firstName, lastName, email, employeeId;

    // Retains the existing constructor for password, employee ID, and name changes.
    public CredentialsChange(String adminEmployeeId, String adminPassword,
            String field1, String field2, CredentialsChangeType request)
	{
        super(adminEmployeeId, adminPassword);
        this.field1 = field1;
        this.field2 = field2;
		changeRequested = request;
    }

    @Override
	public String Execute()
	{
        if (changeRequested == null)
			return "Invalid Request Type!";
        if (GlobalFlags.users == null || GlobalFlags.passwords == null)
            return "Error database services are not initialized!";
        if(!super.validate())
            return "Invalid Admin Credentials! Use an active administrator employee ID and password.";

		try
		{
            switch (changeRequested)
			{
				case PASSWORD_UPDATE:
                    GlobalFlags.passwords.changePassword(field1, field2);
                    return "Password updated successfully!";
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
