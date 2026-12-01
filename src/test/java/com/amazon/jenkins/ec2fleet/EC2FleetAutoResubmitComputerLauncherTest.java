package com.amazon.jenkins.ec2fleet;

import hudson.model.Action;
import hudson.model.Actionable;
import hudson.model.CauseAction;
import hudson.model.Executor;
import hudson.model.FreeStyleBuild;
import hudson.model.FreeStyleProject;
import hudson.model.ParametersAction;
import hudson.model.Queue;
import hudson.model.Result;
import hudson.model.Slave;
import hudson.model.TaskListener;
import hudson.model.queue.SubTask;
import hudson.slaves.ComputerLauncher;
import jenkins.model.Jenkins;
import jenkins.model.queue.AsynchronousExecution;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.Arrays;
import java.util.Collections;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

@SuppressWarnings("ArraysAsListWithZeroOrOneArgument")
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class EC2FleetAutoResubmitComputerLauncherTest {
    @Test
    void taskCompleted_should_resubmit_task_with_current_workflowrun_executable() {
        // Setup: the current executable is a WorkflowRun, and the task is a WorkflowJob
        when(executor1.getCurrentExecutable()).thenReturn(workflowRun);
        when(workflowRun.getParent()).thenReturn(workflowJob);
        when(workflowJob.getOwnerTask()).thenReturn(workflowJob);
        when(workflowRun.getActions(any())).thenReturn(Collections.singletonList(action1));
        when(computer.getExecutors()).thenReturn(Arrays.asList(executor1));

        new EC2FleetAutoResubmitComputerLauncher(baseComputerLauncher)
                .afterDisconnect(computer, taskListener);

        verify(queue).schedule2(eq(workflowJob), anyInt(), eq(Arrays.asList(action1)));
        verify(workflowRun, times(1)).getActions(any());
    }

    private MockedStatic<Jenkins> mockedJenkins;

    private MockedStatic<Queue> mockedQueue;

    @Mock
    private ComputerLauncher baseComputerLauncher;

    @Mock
    private TaskListener taskListener;

    @Mock
    private Action action1;

    @Mock
    private Executor executor1;

    @Mock
    private Executor executor2;

    private Actionable executable1;

    @Mock
    private Queue.Executable executable2;

    @Mock
    private Slave agent;

    @Mock
    private EC2FleetNodeComputer computer;

    @Mock
    private Jenkins jenkins;

    @Mock
    private Queue queue;

    @Mock
    private SubTask subTask1;

    @Mock
    private SubTask subTask2;

    @Mock
    private Queue.Task task1;

    @Mock
    private Queue.Task task2;

    @Mock
    private EC2FleetNode fleetNode;

    @Mock
    private EC2FleetCloud cloud;

    @Mock
    private WorkflowJob workflowJob;

    @Mock
    private WorkflowRun workflowRun;

    @BeforeEach
    void before() {
        executable1 = mock(Actionable.class, withSettings().extraInterfaces(Queue.Executable.class));

        when(computer.getDisplayName()).thenReturn("i-12");

        mockedJenkins = Mockito.mockStatic(Jenkins.class);
        mockedJenkins.when(Jenkins::get).thenReturn(jenkins);
        mockedQueue = Mockito.mockStatic(Queue.class);
        mockedQueue.when(Queue::getInstance).thenReturn(queue);

        when(agent.getNumExecutors()).thenReturn(1);

        when(fleetNode.getDisplayName()).thenReturn("fleet node name");

        when(((Queue.Executable) executable1).getParent()).thenReturn(subTask1);
        when(executable2.getParent()).thenReturn(subTask2);

        when(subTask1.getOwnerTask()).thenReturn(task1);
        when(subTask2.getOwnerTask()).thenReturn(task2);

        when(executor1.getCurrentExecutable()).thenReturn((Queue.Executable) executable1);
        when(executor2.getCurrentExecutable()).thenReturn(executable2);

        when(computer.getExecutors()).thenReturn(Arrays.asList(executor1, executor2));
        when(computer.isOffline()).thenReturn(true);

        when(computer.getCloud()).thenReturn(cloud);
    }

    @AfterEach
    void after() {
        mockedQueue.close();
        mockedJenkins.close();
    }

    @Test
    void afterDisconnect_should_do_nothing_if_still_online() {
        when(computer.isOffline()).thenReturn(false);
        new EC2FleetAutoResubmitComputerLauncher(baseComputerLauncher)
                .afterDisconnect(computer, taskListener);
        verifyNoInteractions(queue);
    }

    @Test
    void afterDisconnect_should_do_nothing_if_offline_but_no_executable() {
        when(computer.getExecutors()).thenReturn(Arrays.asList(executor1));
        when(executor1.getCurrentExecutable()).thenReturn(null);
        new EC2FleetAutoResubmitComputerLauncher(baseComputerLauncher)
                .afterDisconnect(computer, taskListener);
        verifyNoInteractions(queue);
    }

    @Test
    void taskCompleted_should_resubmit_task_if_offline_and_has_executable() {
        when(computer.getExecutors()).thenReturn(Arrays.asList(executor1));
        new EC2FleetAutoResubmitComputerLauncher(baseComputerLauncher)
                .afterDisconnect(computer, taskListener);
        verify(queue).schedule2(eq(task1), anyInt(), eq(Collections.emptyList()));
        verifyNoMoreInteractions(queue);
    }

    @Test
    void taskCompleted_should_not_resubmit_task_if_offline_but_disabled() {
        when(cloud.isDisableTaskResubmit()).thenReturn(true);
        when(computer.getExecutors()).thenReturn(Arrays.asList(executor1));
        new EC2FleetAutoResubmitComputerLauncher(baseComputerLauncher)
                .afterDisconnect(computer, taskListener);
        verifyNoInteractions(queue);
    }

    @Test
    void taskCompleted_should_resubmit_task_for_all_executors() {
        new EC2FleetAutoResubmitComputerLauncher(baseComputerLauncher)
                .afterDisconnect(computer, taskListener);
        verify(queue).schedule2(eq(task1), anyInt(), eq(Collections.emptyList()));
        verify(queue).schedule2(eq(task2), anyInt(), eq(Collections.emptyList()));
        verifyNoMoreInteractions(queue);
    }

    @Test
    void taskCompleted_should_abort_executors_during_resubmit() {
        new EC2FleetAutoResubmitComputerLauncher(baseComputerLauncher)
                .afterDisconnect(computer, taskListener);
        verify(executor1).interrupt(Result.ABORTED, new EC2ExecutorInterruptionCause("i-12"));
        verify(executor2).interrupt(Result.ABORTED, new EC2ExecutorInterruptionCause("i-12"));
    }

    @Test
    void afterDisconnect_should_not_interrupt_synchronous_run() {
        stubFreestyleExecutable();
        when(executor1.getAsynchronousExecution()).thenReturn(null);
        when(computer.getExecutors()).thenReturn(Collections.singletonList(executor1));

        new EC2FleetAutoResubmitComputerLauncher(baseComputerLauncher)
                .afterDisconnect(computer, taskListener);

        verify(executor1, never()).interrupt(any(Result.class), any(EC2ExecutorInterruptionCause.class));
        verify(queue).schedule2(eq(task1), anyInt(), eq(Collections.emptyList()));
    }

    @Test
    void afterDisconnect_should_interrupt_run_parked_in_asynchronous_execution() {
        stubFreestyleExecutable();
        when(executor1.getAsynchronousExecution()).thenReturn(mock(AsynchronousExecution.class));
        when(computer.getExecutors()).thenReturn(Collections.singletonList(executor1));

        new EC2FleetAutoResubmitComputerLauncher(baseComputerLauncher)
                .afterDisconnect(computer, taskListener);

        verify(executor1).interrupt(Result.ABORTED, new EC2ExecutorInterruptionCause("i-12"));
        verify(queue).schedule2(eq(task1), anyInt(), eq(Collections.emptyList()));
    }

    private void stubFreestyleExecutable() {
        FreeStyleBuild build = mock(FreeStyleBuild.class);
        FreeStyleProject project = mock(FreeStyleProject.class);
        doReturn(project).when(build).getParent();
        doReturn(task1).when((SubTask) project).getOwnerTask();
        doReturn(Collections.emptyList()).when(build).getAllActions();
        doReturn(build).when(executor1).getCurrentExecutable();
    }

    @Test
    void taskCompleted_should_resubmit_only_cause_and_parameter_actions() {
        CauseAction cause = mock(CauseAction.class);
        ParametersAction parameters = mock(ParametersAction.class);
        Action transientAction = mock(Action.class);
        doReturn(Arrays.asList(cause, parameters, transientAction)).when(executable1).getAllActions();
        when(computer.getExecutors()).thenReturn(Arrays.asList(executor1));

        new EC2FleetAutoResubmitComputerLauncher(baseComputerLauncher)
                .afterDisconnect(computer, taskListener);

        // Transient actions (and other build-produced actions) must not be scheduled.
        // They are persisted on the new build and, when they still point at the old Run,
        // Jenkins 2.580+ refuses to load that build.
        verify(queue).schedule2(eq(task1), anyInt(), eq(Arrays.asList(cause, parameters)));
        verifyNoMoreInteractions(queue);
    }

    @Test
    void taskCompleted_should_not_duplicate_workflow_parameters_or_copy_other_actions() {
        CauseAction cause = mock(CauseAction.class);
        ParametersAction parameters = mock(ParametersAction.class);
        Action transientAction = mock(Action.class);
        when(executor1.getCurrentExecutable()).thenReturn(workflowRun);
        when(workflowRun.getParent()).thenReturn(workflowJob);
        when(workflowJob.getOwnerTask()).thenReturn(workflowJob);
        when(workflowRun.getActions(any())).thenReturn(Collections.singletonList(parameters));
        doReturn(Arrays.asList(parameters, cause, transientAction)).when(workflowRun).getAllActions();
        when(computer.getExecutors()).thenReturn(Arrays.asList(executor1));

        new EC2FleetAutoResubmitComputerLauncher(baseComputerLauncher)
                .afterDisconnect(computer, taskListener);

        verify(queue).schedule2(eq(workflowJob), anyInt(), eq(Arrays.asList(parameters, cause)));
        verifyNoMoreInteractions(queue);
    }

    @Test
    void taskCompleted_should_resubmit_task_with_build_actions() {
    when(subTask1.getOwnerTask()).thenReturn(workflowJob);
    when(workflowJob.getLastBuild()).thenReturn(workflowRun);
        when(workflowRun.getActions(any())).thenReturn((Collections.singletonList(action1)));
        when(computer.getExecutors()).thenReturn(Arrays.asList(executor1));
        new EC2FleetAutoResubmitComputerLauncher(baseComputerLauncher)
                .afterDisconnect(computer, taskListener);
        verify(queue).schedule2(eq(workflowJob), anyInt(), eq(Arrays.asList(action1)));
        verify(workflowRun, times(1)).getActions(any());
    }

}
