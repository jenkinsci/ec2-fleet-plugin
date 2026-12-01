package com.amazon.jenkins.ec2fleet;

import com.amazon.jenkins.ec2fleet.aws.EC2Api;
import com.amazon.jenkins.ec2fleet.fleet.EC2Fleet;
import com.amazon.jenkins.ec2fleet.fleet.EC2Fleets;
import hudson.Functions;
import hudson.model.Action;
import hudson.model.Cause;
import hudson.model.CauseAction;
import hudson.model.FreeStyleBuild;
import hudson.model.FreeStyleProject;
import hudson.model.Node;
import hudson.model.ParametersAction;
import hudson.model.ParametersDefinitionProperty;
import hudson.model.Result;
import hudson.model.StringParameterDefinition;
import hudson.model.StringParameterValue;
import hudson.model.labels.LabelAtom;
import hudson.model.queue.QueueTaskFuture;
import hudson.slaves.OfflineCause;
import hudson.tasks.BatchFile;
import hudson.tasks.Shell;
import jenkins.model.TransientActionFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.jvnet.hudson.test.TestExtension;
import org.mockito.Mockito;
import software.amazon.awssdk.services.ec2.Ec2Client;
import software.amazon.awssdk.services.ec2.model.*;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

@SuppressWarnings({"deprecation"})
class AutoResubmitIntegrationTest extends IntegrationTest {

    private EC2FleetCloud.ExecutorScaler noScaling;

    @BeforeEach
    void before() {
        EC2Fleet ec2Fleet = mock(EC2Fleet.class);

        EC2Fleets.setGet(ec2Fleet);

        EC2Api ec2Api = spy(EC2Api.class);
        Registry.setEc2Api(ec2Api);

        when(ec2Fleet.getState(anyString(), anyString(), nullable(String.class), anyString())).thenReturn(
                new FleetStateStats("", 1, FleetStateStats.State.active(), Collections.singleton("i-1"),
                        Collections.emptyMap()));

        Ec2Client amazonEC2 = mock(Ec2Client.class);
        when(ec2Api.connect(anyString(), anyString(), Mockito.nullable(String.class))).thenReturn(amazonEC2);

        final Instance instance = Instance.builder()
                .state(InstanceState.builder().name(InstanceStateName.RUNNING)
                        .build())
                .publicIpAddress("public-io")
                .instanceId("i-1")
                .build();

        when(amazonEC2.describeInstances(any(DescribeInstancesRequest.class))).thenReturn(
                DescribeInstancesResponse.builder().reservations(
                        Reservation.builder().instances(
                                instance
                        )
                        .build())
                .build());

        noScaling = new EC2FleetCloud.NoScaler();
    }

    @Test
    void should_successfully_resubmit_freestyle_task() throws Exception {
        EC2FleetCloud cloud = new EC2FleetCloud("TestCloud", "credId", null, "region",
                null, "fId", "momo", null, new LocalComputerConnector(j), false, false,
                0, 0, 10, 0, 1, false, true,
                "-1", false, 0, 0,
                10, false, false, noScaling);
        j.jenkins.clouds.add(cloud);

        // Use a longer-running task to ensure disconnect happens during execution.
        List<QueueTaskFuture> rs = enqueTask(1, 30);
        triggerSuggestReviewNow();

        assertAtLeastOneNode();

        final Node node = j.jenkins.getNodes().get(0);
        assertQueueIsEmpty();

        System.out.println("disconnect node");
        // Regardless of cause for disconnect, we should resubmit the job
        node.toComputer().disconnect(new OfflineCause.ByCLI("disconnect"));

        // due to test nature job could be failed if started or aborted as we call disconnect
        // in prod code it's not matter
        assertLastBuildResult(Result.FAILURE, Result.ABORTED);

        node.toComputer().connect(true);
        assertNodeIsOnline(node);
        assertQueueAndNodesIdle(node);

        assertEquals(1, j.jenkins.getProjects().size());
        assertEquals(Result.SUCCESS, j.jenkins.getProjects().get(0).getLastBuild().getResult());
        assertEquals(2, j.jenkins.getProjects().get(0).getBuilds().size());

        cancelTasks(rs);
    }

    @Test
    void should_successfully_resubmit_parametrized_task() throws Exception {
        EC2FleetCloud cloud = new EC2FleetCloud("TestCloud", "credId", null, "region",
                null, "fId", "momo", null, new LocalComputerConnector(j), false, false,
                0, 0, 10, 0, 1, false, true,
                "-1", false, 0, 0,
                10, false, false, noScaling);
        j.jenkins.clouds.add(cloud);

        List<QueueTaskFuture> rs = new ArrayList<>();
        final FreeStyleProject project = j.createFreeStyleProject();
        project.setAssignedLabel(new LabelAtom("momo"));
        project.addProperty(new ParametersDefinitionProperty(new StringParameterDefinition("number", "opa")));
        /*
        example of actions for project

        actions = {CopyOnWriteArrayList@14845}  size = 2
            0 = {ParametersAction@14853}
            safeParameters = {TreeSet@14855}  size = 0
            parameters = {ArrayList@14856}  size = 1
            0 = {StringParameterValue@14862} "(StringParameterValue) number='1'"
            value = "1"
            name = "number"
            description = ""
            parameterDefinitionNames = {ArrayList@14857}  size = 1
            0 = "number"
            build = null
            run = {FreeStyleBuild@14834} "parameter #14"
         */
        project.getBuildersList().add(Functions.isWindows() ? new BatchFile("Ping -n %number% 127.0.0.1 > nul") : new Shell("sleep ${number}"));

        rs.add(project.scheduleBuild2(0,
                new ParametersAction(new StringParameterValue("number", "30")),
                new CauseAction(new Cause.UserIdCause("tester"))));

        triggerSuggestReviewNow();
        assertAtLeastOneNode();

        final Node node = j.jenkins.getNodes().get(0);
        assertQueueIsEmpty();

        System.out.println("disconnect node");
        // Regardless of cause for disconnect, we should resubmit the job
        node.toComputer().disconnect(new OfflineCause.ChannelTermination(new UnsupportedOperationException("Test")));

        assertLastBuildResult(Result.FAILURE, Result.ABORTED);

        node.toComputer().connect(true);
        assertNodeIsOnline(node);
        assertQueueAndNodesIdle(node);

        assertEquals(1, j.jenkins.getProjects().size());
        FreeStyleBuild resubmitted = project.getLastBuild();
        assertEquals(Result.SUCCESS, resubmitted.getResult());
        assertEquals(2, project.getBuilds().size());
        assertEquals("30", resubmitted.getAction(ParametersAction.class).getParameter("number").getValue());
        Cause.UserIdCause cause = resubmitted.getAction(CauseAction.class).findCause(Cause.UserIdCause.class);
        assertNotNull(cause);
        assertEquals("tester", cause.getUserId());

        // The factory still contributes OldRunAction, but resubmit must not persist it.
        // Persisting a transient action that points at the previous Run is what Jenkins
        // 2.580+ refuses to load.
        assertTrue(resubmitted.getAllActions().stream().anyMatch(OldRunAction.class::isInstance));
        assertTrue(resubmitted.getActions().stream().noneMatch(OldRunAction.class::isInstance));

        // Jenkins 2.580+ refuses to load a build that saved a transient action
        // still pointing at the previous Run. Reloading here keeps that regression covered.
        String projectName = project.getFullName();
        j.jenkins.reload();
        FreeStyleProject reloaded = j.jenkins.getItemByFullName(projectName, FreeStyleProject.class);
        assertNotNull(reloaded);
        // The interrupted build must still be on disk. executor.interrupt during
        // Run.execute's build.xml write drops it on restart.
        FreeStyleBuild interrupted = reloaded.getBuildByNumber(1);
        assertNotNull(interrupted);
        assertTrue(interrupted.getResult() == Result.FAILURE || interrupted.getResult() == Result.ABORTED);
        FreeStyleBuild reloadedBuild = reloaded.getBuildByNumber(2);
        assertNotNull(reloadedBuild);
        assertEquals(Result.SUCCESS, reloadedBuild.getResult());
        assertEquals("30", reloadedBuild.getAction(ParametersAction.class).getParameter("number").getValue());
        assertTrue(reloadedBuild.getActions().stream().noneMatch(OldRunAction.class::isInstance));

        cancelTasks(rs);
    }

    /**
     * Stand-in for core/plugin transient actions such as {@code EditRunAction}
     * and display-url-api {@code RunDisplayAction}.
     */
    public static class OldRunAction implements Action {
        @Override
        public String getIconFileName() {
            return null;
        }

        @Override
        public String getDisplayName() {
            return "old run";
        }

        @Override
        public String getUrlName() {
            return null;
        }
    }

    @TestExtension("should_successfully_resubmit_parametrized_task")
    public static class OldRunActionFactory extends TransientActionFactory<FreeStyleBuild> {
        @Override
        public Class<FreeStyleBuild> type() {
            return FreeStyleBuild.class;
        }

        @Override
        public Collection<? extends Action> createFor(FreeStyleBuild target) {
            return Collections.singletonList(new OldRunAction());
        }
    }

    @Test
    void should_not_resubmit_if_disabled() throws Exception {
        EC2FleetCloud cloud = new EC2FleetCloud("TestCloud", "credId", null, "region",
                null, "fId", "momo", null, new LocalComputerConnector(j), false, false,
                0, 0, 10, 0, 1, false, true,
                "-1", true, 0, 0, 10, false, false, noScaling);
        j.jenkins.clouds.add(cloud);

        // Use a longer-running task to ensure disconnect happens during execution.
        List<QueueTaskFuture> rs = enqueTask(1, 30);
        triggerSuggestReviewNow();

        assertAtLeastOneNode();

        final Node node = j.jenkins.getNodes().get(0);
        assertQueueIsEmpty();

        System.out.println("disconnect node");
        // Regardless of cause for disconnect, we should resubmit the job
        node.toComputer().disconnect(new OfflineCause.IdleOfflineCause());

        assertLastBuildResult(Result.FAILURE, Result.ABORTED);

        node.toComputer().connect(true);
        assertNodeIsOnline(node);
        assertQueueAndNodesIdle(node);

        assertEquals(1, j.jenkins.getProjects().size());
        assertEquals(Result.FAILURE, j.jenkins.getProjects().get(0).getLastBuild().getResult());
        assertEquals(1, j.jenkins.getProjects().get(0).getBuilds().size());

        cancelTasks(rs);
    }

}
