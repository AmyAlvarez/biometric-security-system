package com.biometric.logic;

public class NewUserRequest  extends Request
{
    // Stores the information rgarding the new user
    private String firstName, lastName, email, employeeId;

    // Generate a NewUserRequest to add to the database a new user.
    // Each change type must begin with a valid adminPassword & adminEmployeeId.
    public NewUserRequest(String adminEmployeeId, String adminPassword,
            String firstName, String lastName, String email, String employeeId)
    {
        // Generates a standard Request object for validation
        super(adminEmployeeId, adminPassword);

        // Intializes new user info
        this.firstName = firstName;
        this.lastName = lastName;
        this.email = email;
        this.employeeId = employeeId;
	}

    // Attempts to create the new user on the database
    @Override
	public String Execute()
	{
        // Validates that we have been able to establish a connection witht the database
        if (GlobalFlags.users == null || GlobalFlags.passwords == null)
        {
            // We have been unable to establish connection
            return "Error database services are not initialized!";
        }

        // Validates the adminEmployeeId & adminPassword to ensure sensitive info is protected
        if(!super.validate())
        {
            // The associated admin cert (adminEmployeeId & adminPassword) is invalid
            return "Invalid Admin Credentials! Use an active administrator employee ID and password.";
        }

        // Attempts to add the user
		try
		{
            // Adding user
            GlobalFlags.users.addUser(firstName, lastName, email, employeeId);
        }
        catch (IllegalArgumentException error)
        {
            // There was an error with adding user
            return "Error: " + error.getMessage();
        }

        // User addition was successful
        return "User added successfully! No permissions or face enrollment have been assigned.";
    }
}
