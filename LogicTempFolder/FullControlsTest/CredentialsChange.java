public class CredentialsChange extends Request
{
	private String newUsername, newPassword;
	private String oldUsername, oldPassword;
	private boolean requestValid;
	private CredentialsChangeType changeRequested;
	
	public CredentialsChange(String adminUsername, String adminPassword, String field1, String field2, CredentialsChangeType request)
	{
		super(adminUsername, adminPassword);
		changeRequested = request;
		requestValid = super.validate();
		
		switch(changeRequested)
		{
			case NEW_USER:
				newUsername = field1;
				newPassword = field2;
				break;
			case PASSWORD_UPDATE:
				oldPassword = field1;
				newPassword = field2;
				break;
			case USERNAME_UPDATE:
				oldUsername = field1;
				newUsername = field2;
				break;
			default:
				requestValid = false;
				break;
		}
	}
	
	public String Execute()
	{
		if(!requestValid)
		{
			return "Invalid Request Type!";
		}
		
		switch(changeRequested)
		{
			case NEW_USER:
				addUser();
				break;
			case PASSWORD_UPDATE:
				passwordUpdate();
				break;
			case USERNAME_UPDATE:
				usernameUpdate();
				break;
			default:
				break;
		}
		
		return "Successful Update!";
	}
	
	private void addUser()
	{
		
	}
	
	private void passwordUpdate()
	{
		
	}
	
	private void usernameUpdate()
	{
		
	}
}