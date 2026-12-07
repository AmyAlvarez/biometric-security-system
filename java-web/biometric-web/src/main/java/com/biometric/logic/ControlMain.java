package com.biometric.logic;

// I am not going to run you through each import just know they are necissary
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.InetAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.Arrays;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import com.biometric.biometric_web.BiometricWebApplication;
import com.biometric.biometric_web.AccessLogService;
import com.biometric.biometric_web.LockStatusService;
import com.biometric.biometric_web.UserService;
import com.biometric.biometric_web.LogAccessPasswordService;
import com.biometric.biometric_web.LogPasswordSetup;

public class ControlMain
{
	// This is the main method that allows for the running of the full controls system
	public static void main(String[] args)
	{
		// Set the first admin password from a terminal before starting the server/GUI.
		if (Arrays.asList(args).contains("--setup-log-password"))
		{
			LogPasswordSetup.main(new String[0]);
			return;
		}

		// Store if a python script is already running the java system
		boolean startedByPython = Arrays.asList(args).contains("--from-python");

		// Store if we want to display the gui durring this run
		boolean showGui = Arrays.asList(args).contains("--gui");

		// Check if a python script is already running the java system
		if(!startedByPython)
		{
			// Wrestle control back from the python system
			fight();
		}

		// Declare the Spring Boot API
		SpringApplication application = new SpringApplication(BiometricWebApplication.class);

		// Spring defaults to headless mode; desktop controls need AWT enabled.
		application.setHeadless(!showGui);

		// Boot up Srping Boot
		ConfigurableApplicationContext spring = application.run(args);

		// Retrieves the AccessLogService class that allows us to recieve and upload logs to the database
		// (This has to be done in order to avoid runtime dependencies)
		GlobalFlags.accessLogs = spring.getBean(AccessLogService.class);

		// Retrieves the LockStatusService class that allows us to recieve and upload lock statuses to the database
		// (This has to be done in order to avoid runtime dependencies)
		GlobalFlags.lockStates = spring.getBean(LockStatusService.class);

		// Retrieves the UserService class that allows us to make changes & view the user info on the database
		// (This has to be done in order to avoid runtime dependencies)
		GlobalFlags.users = spring.getBean(UserService.class);

		// Retrieves the LogAccessPasswordService class that allows us to validate user info on the database
		// (This has to be done in order to avoid runtime dependencies)
		GlobalFlags.passwords = spring.getBean(LogAccessPasswordService.class);

		// Generates a new bridge to Python for the camera or test code to connect to
		Thread bridge = new Thread(new PythonBridge());

		// Starts up the bridge
		bridge.start();

		// Checks if we need to open the GUI
		if (showGui)
		{
			// Starts up the GUI
			RequestGui.open();
		}
	}

	// This command fights back primary control of the java logic from the Python script's JVM
	private static void fight()
	{
		try (Socket old = new Socket(InetAddress.getLoopbackAddress(), PythonBridge.PORT);
			PrintWriter out = new PrintWriter(old.getOutputStream(), true);
			BufferedReader in = new BufferedReader(new InputStreamReader(old.getInputStream())))
		{
			old.setSoTimeout(2000);
			System.out.println("Another instance is running, asking it to shut down");
			out.println("SHUTDOWN");
			in.readLine();
		}
		catch (SocketTimeoutException e)
		{
			System.out.println("No reply to SHUTDOWN, waiting to see if the port frees up anyway");
		}
		catch (IOException e)
		{
			return;
		}

		for(int i=0; i<50; i++)
		{
			try (Socket probe = new Socket(InetAddress.getLoopbackAddress(), PythonBridge.PORT))
			{

			}
			catch (IOException e)
			{
				return;
			}
			try
			{
				Thread.sleep(200);
			}
			catch (InterruptedException e)
			{
				return;
			}
		}
	}
}
