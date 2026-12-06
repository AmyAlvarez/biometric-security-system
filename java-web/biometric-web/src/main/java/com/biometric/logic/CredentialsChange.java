package com.biometric.logic;

// Credentials change objects are generated whenever a  user wants to update a database user's username, passcode, or password.
// Each of these updates can only be done seperately (May not be done all at once)
public class CredentialsChange extends Request
{
    // Stores the existing identifier in the field1 variable. While field2 contains the updated info.
    private final String field1;
    private final String field2;

    //Declares what type of change we will be implementing (for a full list of available otions view CredentialsChangeType.java)
    private final CredentialsChangeType changeRequested;

    // Generate a CredentialsChange to modify existing database info on passwords, employee IDs, or usernames.
    // Each change type must begin with a valid adminPassword & adminEmployeeId.
    // Here are what fields 1 & 2 equate to for each request type:
    //  1) PASSWORD_UPDATE: field1 = employeeId, field2 = newPassword
    //  2) USERNAME_UPDATE: field1 = oldUserID, field2 = newUserID
    //  3) NAME_UPDATE: field1 = oldName, field2 = newName
    public CredentialsChange(String adminEmployeeId, String adminPassword,
            String field1, String field2, CredentialsChangeType request)
	{
        // Generates a standard Request object for validation
        super(adminEmployeeId, adminPassword);
        
        // Stores the associated fields' info
        this.field1 = field1;
        this.field2 = field2;

        // Stores the requested change
		changeRequested = request;
    }

    // Call to excute the change described in the current CredentialsChange object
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

        // Attempts the requested change
		try
		{
            // Identifies selected change
            switch (changeRequested)
			{
				case PASSWORD_UPDATE:
                    // User has requested a password update
                    GlobalFlags.passwords.changePassword(field1, field2);
                    return "Password updated successfully!";

				case USERNAME_UPDATE:
                    // User has requested a username update
                    GlobalFlags.users.updateUserID(field1, field2);
                    return "Successful Update!";

				case NAME_UPDATE:
                    // User has requested a name update
                    GlobalFlags.users.updateUser(field1, field2);
                    return "Successful Update!";

				default:
                    // User has requested an invalid update
					return "Invalid Request Type!";
			}
		}
        catch (IllegalArgumentException error)
        {
            // There was an error with generating the associated update
            return "Error: " + error.getMessage();
        }
	}
}
