package com.biometric.logic;

public class NewUserRequest  extends Request
{
    private final CredentialsChangeType changeRequested;
    private String firstName, lastName, email, employeeId;

    // Adding an employee needs all required users-table fields, rather than a login/password pair.
    public NewUserRequest(String adminEmployeeId, String adminPassword,
            String firstName, String lastName, String email, String employeeId)
    {
        super(adminEmployeeId, adminPassword);
        this.firstName = firstName;
        this.lastName = lastName;
        this.email = email;
        this.employeeId = employeeId;
	}

        @Override
	public String Execute()
	{
        if (GlobalFlags.users == null || GlobalFlags.passwords == null)
            return "Error database services are not initialized!";
        if(!super.validate())
            return "Invalid Admin Credentials! Use an active administrator employee ID and password.";
        
        GlobalFlags.users.addUser(firstName, lastName, email, employeeId);
        return "User added successfully! No permissions or face enrollment have been assigned.";
    }
}
