package com.biometric.logic;

// The logs are handed to the system as List so we need to include this library
import java.util.List;
// We need this to convert the List data over to a more managable String output
import java.util.Map;

// InformationRequest objects are generated whenever a user wants to pull access logs, user lists, or lock statuses from the database.
// Each of these logs can only be done seperately (May not be done all at once)
public class InformationRequest extends Request
{
	// Declares what type of info we will be requesting (for a full list of available options view InfoType.java)
	private InfoType infoRequested;
	
	// Generate a InformationRequest to pull existing database info on logs, users, or locks.
    // Each request must begin with a valid adminPassword & adminEmployeeId.
    // Here is what each requested InfoType returns:
    //  1) LOG: returns the access logs from the cameras
    //  2) USERS: returns the information of each database user
    //  3) LOCKS_STATUS: returns the database status of each of the lock objects
	public InformationRequest(String username, String password, InfoType requested)
	{
		// Generates a standard Request object for validation
		super(username, password);

		// Stores the requested info's type
		infoRequested = requested;
	}
	
	public String Execute()
	{
		// Validates that we have been able to establish a connection witht the database
        if (GlobalFlags.accessLogs == null || GlobalFlags.users == null || GlobalFlags.lockStates == null)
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
			// Identifies requested info
			switch(infoRequested)
			{
				case LOG:
					// User has requested a the access log
					return logPull();
				case USERS:
					// User has requested the user list
					return userPull();
				case LOCKS_STATUS:
					// User has requested the lock states
					return lockPull();
				default:
					// User has requested an invalid info type
					return "Invalid Request Type!";
			}
		}
		catch (IllegalArgumentException error)
        {
            // There was an error with generating the associated info request
            return "Error: " + error.getMessage();
        }
	}
	
	// Logic for converrting the logged info into a string
	private String logPull()
	{
		// Retrieves the database logs
		List<Map<String, Object>> logs = GlobalFlags.accessLogs.getRecentLogs();

		// Validates the logs do in fact exist
		if(logs.isEmpty())
		{
			// The logs do not exist or none have been made yet
			return "No logs found!";
		}

		// Declares & initializes the output String object ("list")
		String list = "";

		// Itterates through the logs and converts them into a single string
		for(int i=0; i<logs.size(); i++)
		{
			// Retrieves logs[i] & stores it temporarily in the new variable log
			Map<String, Object> log = logs.get(i);

			// Checks if we need to add a new line character (skips adding it before the first log)
			if(i > 0)
			{
				// Adds a new line character to seperate the logs
				list += "\n";
			}

			// Adds the log entry into the output
			list += log.get("attempted_at")+" | "+log.get("employee_name")+" | "+log.get("employee_id")+" | "+log.get("access_result")+" | "+log.get("reason");
		}

		// Returns the full list of access logs
		return list;
	}

	// Logic for converting the database users list into a string
	private String userPull()
	{
		// Gets the list of all database users and stores it into a String array
		String[] users = GlobalFlags.users.getUsers();

		// Checks if the array of users is empty
		if(users.length == 0)
		{
			// Returns that the list is empty
			return "No users found!";
		}

		// Converts the array into a single string and returns it
		return String.join("\n", users);
	}

	// Logic for converting the database lock states list into a string
	private String lockPull()
	{
		// Yay it is already in a string so just directly return it
		return GlobalFlags.lockStates.getLockStates();
	}
}