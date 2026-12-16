package edu.depauw.dep10.driver;

import java.util.ArrayList;
import java.util.List;

import com.beust.jcommander.Parameter;

public class CommandDcl {
	@Parameter(description = "source")
	public List<String> sourceList = new ArrayList<>();

	@Parameter(names = { "-h", "--help" }, description = "Display this help message and exit.", help = true, order = 0)
	public boolean showHelp = false;

	@Parameter(names = "-s", description = "Name of source file.", order = 1)
	public String sourceFile = null;

	@Parameter(names = "-o", description = "Name of output file.", order = 2)
	public String outputFile = null;
	
	@Parameter(names = "-e", description = "Name of error file.", order = 3)
	public String errorFile = null;
}