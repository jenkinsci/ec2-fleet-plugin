package com.amazon.jenkins.ec2fleet;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.greaterThan;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.nullable;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.amazon.jenkins.ec2fleet.aws.AwsPermissionChecker;
import com.amazon.jenkins.ec2fleet.aws.EC2Api;
import com.amazon.jenkins.ec2fleet.aws.RegionInfo;
import com.amazon.jenkins.ec2fleet.fleet.AutoScalingGroupFleet;
import com.amazon.jenkins.ec2fleet.fleet.EC2Fleet;
import com.amazon.jenkins.ec2fleet.fleet.EC2Fleets;
import com.amazon.jenkins.ec2fleet.fleet.EC2SpotFleet;
import hudson.ExtensionList;
import hudson.PluginManager;
import hudson.model.Computer;
import hudson.model.Executor;
import hudson.model.Label;
import hudson.model.Queue;
import hudson.model.LabelFinder;
import hudson.model.Node;
import hudson.model.labels.LabelAtom;
import hudson.slaves.Cloud;
import hudson.slaves.ComputerConnector;
import hudson.slaves.NodeProvisioner;
import hudson.util.FormValidation;
import hudson.util.FormValidation.Kind;
import hudson.util.ListBoxModel;
import java.io.IOException;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import jenkins.model.Jenkins;
import jenkins.model.Nodes;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.ec2.Ec2Client;
import software.amazon.awssdk.services.ec2.model.*;

@SuppressWarnings("unchecked")
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class EC2FleetCloudTest {

    private MockedStatic<EC2Fleets> mockedEc2Fleets;

    private MockedStatic<FleetStateStats> mockedFleetStateStats;

    private MockedStatic<LabelFinder> mockedLabelFinder;

    private MockedStatic<Jenkins> mockedJenkins;

    private SpotFleetRequestConfig spotFleetRequestConfig1;
    private SpotFleetRequestConfig spotFleetRequestConfig2;
    private SpotFleetRequestConfig spotFleetRequestConfig3;
    private SpotFleetRequestConfig spotFleetRequestConfig4;
    private SpotFleetRequestConfig spotFleetRequestConfig5;
    private SpotFleetRequestConfig spotFleetRequestConfig6;
    private SpotFleetRequestConfig spotFleetRequestConfig7;
    private SpotFleetRequestConfig spotFleetRequestConfig8;

    @Mock
    private Jenkins jenkins;

    @Mock
    private PluginManager pluginManager;

    @Mock
    private EC2Fleet ec2Fleet;

    @Mock
    private EC2Api ec2Api;

    @Mock
    private Ec2Client amazonEC2;

    @Mock
    private EC2FleetNodeComputer idleComputer;

    @Mock
    private EC2FleetNodeComputer busyComputer;

    private EC2FleetCloud.ExecutorScaler noScaling;

    private EC2FleetCloud.ExecutorScaler weightedScaling;

    private int MiB_TO_GiB_MULTIPLIER = 1024;

    @BeforeEach
    void before() {
        spotFleetRequestConfig1 = SpotFleetRequestConfig.builder().build();
        spotFleetRequestConfig1 = spotFleetRequestConfig1.toBuilder()
                .spotFleetRequestState(BatchState.ACTIVE)
                .build();
        spotFleetRequestConfig1 = spotFleetRequestConfig1.toBuilder()
                .spotFleetRequestConfig(SpotFleetRequestConfigData.builder()
                        .type(FleetType.MAINTAIN)
                        .build())
                .build();
        spotFleetRequestConfig2 = SpotFleetRequestConfig.builder().build();
        spotFleetRequestConfig2 = spotFleetRequestConfig2.toBuilder()
                .spotFleetRequestState(BatchState.SUBMITTED)
                .build();
        spotFleetRequestConfig2 = spotFleetRequestConfig2.toBuilder()
                .spotFleetRequestConfig(SpotFleetRequestConfigData.builder()
                        .type(FleetType.MAINTAIN)
                        .build())
                .build();
        spotFleetRequestConfig3 = SpotFleetRequestConfig.builder().build();
        spotFleetRequestConfig3 = spotFleetRequestConfig3.toBuilder()
                .spotFleetRequestState(BatchState.MODIFYING)
                .build();
        spotFleetRequestConfig3 = spotFleetRequestConfig3.toBuilder()
                .spotFleetRequestConfig(SpotFleetRequestConfigData.builder()
                        .type(FleetType.MAINTAIN)
                        .build())
                .build();
        spotFleetRequestConfig4 = SpotFleetRequestConfig.builder().build();
        spotFleetRequestConfig4 = spotFleetRequestConfig4.toBuilder()
                .spotFleetRequestState(BatchState.CANCELLED)
                .build();
        spotFleetRequestConfig4 = spotFleetRequestConfig4.toBuilder()
                .spotFleetRequestConfig(SpotFleetRequestConfigData.builder()
                        .type(FleetType.MAINTAIN)
                        .build())
                .build();
        spotFleetRequestConfig5 = SpotFleetRequestConfig.builder().build();
        spotFleetRequestConfig5 = spotFleetRequestConfig5.toBuilder()
                .spotFleetRequestState(BatchState.CANCELLED_RUNNING)
                .build();
        spotFleetRequestConfig5 = spotFleetRequestConfig5.toBuilder()
                .spotFleetRequestConfig(SpotFleetRequestConfigData.builder()
                        .type(FleetType.MAINTAIN)
                        .build())
                .build();
        spotFleetRequestConfig6 = SpotFleetRequestConfig.builder().build();
        spotFleetRequestConfig6 = spotFleetRequestConfig6.toBuilder()
                .spotFleetRequestState(BatchState.CANCELLED_TERMINATING)
                .build();
        spotFleetRequestConfig6 = spotFleetRequestConfig6.toBuilder()
                .spotFleetRequestConfig(SpotFleetRequestConfigData.builder()
                        .type(FleetType.MAINTAIN)
                        .build())
                .build();
        spotFleetRequestConfig7 = SpotFleetRequestConfig.builder().build();
        spotFleetRequestConfig7 = spotFleetRequestConfig7.toBuilder()
                .spotFleetRequestState(BatchState.FAILED)
                .build();
        spotFleetRequestConfig7 = spotFleetRequestConfig7.toBuilder()
                .spotFleetRequestConfig(SpotFleetRequestConfigData.builder()
                        .type(FleetType.MAINTAIN)
                        .build())
                .build();
        spotFleetRequestConfig8 = SpotFleetRequestConfig.builder().build();
        spotFleetRequestConfig8 = spotFleetRequestConfig8.toBuilder()
                .spotFleetRequestState(BatchState.ACTIVE)
                .build();
        spotFleetRequestConfig8 = spotFleetRequestConfig8.toBuilder()
                .spotFleetRequestConfig(SpotFleetRequestConfigData.builder()
                        .type(FleetType.REQUEST)
                        .build())
                .build();

        Registry.setEc2Api(ec2Api);
        mockedEc2Fleets = Mockito.mockStatic(EC2Fleets.class);
        mockedEc2Fleets.when(() -> EC2Fleets.get(anyString())).thenReturn(ec2Fleet);
        mockedJenkins = Mockito.mockStatic(Jenkins.class);
        mockedJenkins.when(Jenkins::get).thenReturn(jenkins);
        Mockito.when(jenkins.getPluginManager()).thenReturn(pluginManager);

        Mockito.when(idleComputer.isIdle()).thenReturn(true);
        Mockito.when(busyComputer.isIdle()).thenReturn(false);

        mockedFleetStateStats = Mockito.mockStatic(FleetStateStats.class);
        mockedLabelFinder = Mockito.mockStatic(LabelFinder.class);

        noScaling = new EC2FleetCloud.NoScaler();
        weightedScaling = new EC2FleetCloud.WeightedScaler();
    }

    @AfterEach
    void after() {
        Registry.setEc2Api(new EC2Api());
        mockedJenkins.close();
        mockedLabelFinder.close();
        mockedFleetStateStats.close();
        mockedEc2Fleets.close();
    }

    @Test
    void canProvision_fleetIsNull() {
        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                null,
                "",
                null,
                null,
                false,
                false,
                0,
                0,
                10,
                0,
                1,
                true,
                false,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                noScaling);

        Label label = new LabelAtom("momo");
        boolean result = fleetCloud.canProvision(new Cloud.CloudState(label, 0));
        assertFalse(result);
    }

    @Test
    void canProvision_restrictUsageLabelIsNull() {
        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "",
                "",
                null,
                null,
                false,
                false,
                0,
                0,
                10,
                0,
                1,
                true,
                true,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                noScaling);

        Label label = null;
        boolean result = fleetCloud.canProvision(new Cloud.CloudState(label, 0));
        assertFalse(result);
    }

    @Test
    void canProvision_LabelNotInLabelString() {
        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "",
                "",
                null,
                null,
                false,
                false,
                0,
                0,
                10,
                0,
                1,
                true,
                false,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                noScaling);

        Label label = new LabelAtom("momo");
        boolean result = fleetCloud.canProvision(new Cloud.CloudState(label, 0));
        assertFalse(result);
    }

    @Test
    void canProvision_LabelInLabelString() {
        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "",
                "label1 momo",
                null,
                null,
                false,
                false,
                0,
                0,
                10,
                0,
                1,
                true,
                false,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                noScaling);

        // have to mock these for the Label.parse(...) call otherwise we get an NPE
        when(jenkins.getLabelAtom("momo")).thenReturn(new LabelAtom("momo"));
        when(jenkins.getLabelAtom("label1")).thenReturn(new LabelAtom("label1"));

        Label label = new LabelAtom("momo");
        boolean result = fleetCloud.canProvision(new Cloud.CloudState(label, 0));
        assertTrue(result);
    }

    @Test
    void provision_shouldProvisionNoneWhenMaxReached() {
        // given
        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);

        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new FleetStateStats(
                        "", 0, FleetStateStats.State.active(), Collections.emptySet(), Collections.emptyMap()));

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "",
                "",
                null,
                null,
                false,
                false,
                0,
                0,
                10,
                0,
                1,
                true,
                false,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                noScaling);

        fleetCloud.setStats(new FleetStateStats(
                "", 10, FleetStateStats.State.active(), Collections.emptySet(), Collections.emptyMap()));

        // when
        Collection<NodeProvisioner.PlannedNode> r = fleetCloud.provision(new Cloud.CloudState(null, 0), 1);

        // then
        assertEquals(0, r.size());
        assertEquals(0, fleetCloud.getToAdd());
    }

    @Test
    void provision_shouldProvisionNoneWhenMaxReachedAndNumExecutorsMoreOne() {
        // given
        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);

        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new FleetStateStats(
                        "", 0, FleetStateStats.State.active(), Collections.emptySet(), Collections.emptyMap()));

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "",
                "",
                null,
                null,
                false,
                false,
                0,
                1,
                8,
                0,
                3,
                true,
                false,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                noScaling);

        fleetCloud.setStats(new FleetStateStats(
                "", 1, FleetStateStats.State.active(), Collections.emptySet(), Collections.emptyMap()));

        // when
        Collection<NodeProvisioner.PlannedNode> r = fleetCloud.provision(new Cloud.CloudState(null, 0), 50);

        // then
        assertEquals(7, r.size());
        assertEquals(7, fleetCloud.getToAdd());
    }

    @Test
    void provision_shouldProvisionNoneWhenMaxReachedAndNumExecutorsMoreOne1() {
        // given
        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);

        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new FleetStateStats(
                        "", 0, FleetStateStats.State.active(), Collections.emptySet(), Collections.emptyMap()));

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "",
                "",
                null,
                null,
                false,
                false,
                0,
                1,
                8,
                0,
                3,
                true,
                false,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                noScaling);

        fleetCloud.setStats(new FleetStateStats(
                "", 7, FleetStateStats.State.active(), Collections.emptySet(), Collections.emptyMap()));

        // when
        Collection<NodeProvisioner.PlannedNode> r = fleetCloud.provision(new Cloud.CloudState(null, 0), 50);

        // then
        assertEquals(1, r.size());
        assertEquals(1, fleetCloud.getToAdd());
    }

    @Test
    void provision_shouldProvisionNoneWhenExceedMax() {
        // given
        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);

        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new FleetStateStats(
                        "", 0, FleetStateStats.State.active(), Collections.emptySet(), Collections.emptyMap()));

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "",
                "",
                null,
                null,
                false,
                false,
                0,
                0,
                9,
                0,
                1,
                true,
                false,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                noScaling);

        fleetCloud.setStats(new FleetStateStats(
                "", 10, FleetStateStats.State.active(), Collections.emptySet(), Collections.emptyMap()));

        // when
        Collection<NodeProvisioner.PlannedNode> r = fleetCloud.provision(new Cloud.CloudState(null, 0), 1);

        // then
        assertEquals(0, r.size());
        assertEquals(0, fleetCloud.getToAdd());
    }

    @Test
    void provision_shouldProvisionIfBelowMax() {
        // given
        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);

        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new FleetStateStats(
                        "", 0, FleetStateStats.State.active(), Collections.emptySet(), Collections.emptyMap()));

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "",
                "",
                null,
                null,
                false,
                false,
                0,
                0,
                10,
                0,
                1,
                true,
                false,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                noScaling);

        fleetCloud.setStats(new FleetStateStats(
                "", 5, FleetStateStats.State.active(), Collections.emptySet(), Collections.emptyMap()));

        // when
        Collection<NodeProvisioner.PlannedNode> r = fleetCloud.provision(new Cloud.CloudState(null, 0), 1);

        // then
        assertEquals(1, r.size());
        assertEquals(1, fleetCloud.getToAdd());
    }

    @Test
    void provision_shouldProvisionNoMoreMax() {
        // given
        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);

        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new FleetStateStats(
                        "", 0, FleetStateStats.State.active(), Collections.emptySet(), Collections.emptyMap()));

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "",
                "",
                null,
                null,
                false,
                false,
                0,
                0,
                10,
                0,
                1,
                true,
                false,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                noScaling);

        fleetCloud.setStats(new FleetStateStats(
                "", 5, FleetStateStats.State.active(), Collections.emptySet(), Collections.emptyMap()));

        // when
        Collection<NodeProvisioner.PlannedNode> r = fleetCloud.provision(new Cloud.CloudState(null, 0), 10);

        // then
        assertEquals(5, r.size());
        assertEquals(5, fleetCloud.getToAdd());
    }

    @Test
    void provision_shouldProvisionNoMoreMaxWhenMultipleCallBeforeUpdate() {
        // given
        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);

        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new FleetStateStats(
                        "", 0, FleetStateStats.State.active(), Collections.emptySet(), Collections.emptyMap()));

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "",
                "",
                null,
                null,
                false,
                false,
                0,
                0,
                10,
                0,
                1,
                true,
                false,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                noScaling);

        fleetCloud.setStats(new FleetStateStats(
                "", 5, FleetStateStats.State.active(), Collections.emptySet(), Collections.emptyMap()));

        // when
        Collection<NodeProvisioner.PlannedNode> r1 = fleetCloud.provision(new Cloud.CloudState(null, 0), 2);
        Collection<NodeProvisioner.PlannedNode> r2 = fleetCloud.provision(new Cloud.CloudState(null, 0), 2);
        Collection<NodeProvisioner.PlannedNode> r3 = fleetCloud.provision(new Cloud.CloudState(null, 0), 5);

        // then
        assertEquals(2, r1.size());
        assertEquals(2, r2.size());
        assertEquals(1, r3.size());
        assertEquals(5, fleetCloud.getToAdd());
    }

    @Test
    void provision_shouldProvisionNoneIfNotYetUpdated() {
        // given
        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);

        // Don't set the status
        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(null);

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "",
                "",
                null,
                null,
                false,
                false,
                0,
                0,
                1,
                0,
                1,
                true,
                false,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                noScaling);

        // when
        Collection<NodeProvisioner.PlannedNode> r = fleetCloud.provision(new Cloud.CloudState(null, 0), 1);

        // then
        assertEquals(0, r.size());
        assertEquals(0, fleetCloud.getToAdd());
    }

    @Test
    void scheduleToTerminate_shouldNotRemoveIfStatsNotUpdated() {
        // given
        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);

        // Don't set the status
        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(null);

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "",
                "",
                null,
                null,
                false,
                false,
                0,
                0,
                1,
                0,
                1,
                true,
                false,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                noScaling);

        // when
        boolean r = fleetCloud.scheduleToTerminate("z", false, EC2AgentTerminationReason.IDLE_FOR_TOO_LONG);

        // then
        assertFalse(r);
    }

    @Test
    void scheduleToTerminate_notRemoveIfBelowMin() {
        // given
        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);

        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new FleetStateStats(
                        "", 0, FleetStateStats.State.active(), Collections.emptySet(), Collections.emptyMap()));

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "",
                "",
                null,
                null,
                false,
                false,
                0,
                1,
                1,
                0,
                1,
                true,
                false,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                noScaling);

        fleetCloud.setStats(new FleetStateStats(
                "", 0, FleetStateStats.State.active(), Collections.emptySet(), Collections.emptyMap()));

        // when
        boolean r = fleetCloud.scheduleToTerminate("z", false, EC2AgentTerminationReason.IDLE_FOR_TOO_LONG);

        // then
        assertFalse(r);
    }

    @Test
    void scheduleToTerminate_notRemoveIfEqualMin() {
        // given
        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);

        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new FleetStateStats(
                        "", 0, FleetStateStats.State.active(), Collections.emptySet(), Collections.emptyMap()));

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "",
                "",
                null,
                null,
                false,
                false,
                0,
                1,
                1,
                0,
                1,
                true,
                false,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                noScaling);

        fleetCloud.setStats(new FleetStateStats(
                "", 1, FleetStateStats.State.active(), Collections.singleton("z"), Collections.emptyMap()));

        // when
        boolean r = fleetCloud.scheduleToTerminate("z", false, EC2AgentTerminationReason.IDLE_FOR_TOO_LONG);

        // then
        assertFalse(r);
    }

    @Test
    void scheduleToTerminate_notRemoveIfEqualMinSpare() {
        // given
        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);

        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new FleetStateStats(
                        "", 0, FleetStateStats.State.active(), Collections.emptySet(), Collections.emptyMap()));
        when(jenkins.getComputers()).thenReturn(new Computer[0]);

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "",
                "",
                null,
                null,
                false,
                false,
                0,
                0,
                5,
                1,
                1,
                true,
                false,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                noScaling);

        fleetCloud.setStats(new FleetStateStats(
                "", 1, FleetStateStats.State.active(), Collections.singleton("z"), Collections.emptyMap()));

        // when
        boolean r = fleetCloud.scheduleToTerminate("z", false, EC2AgentTerminationReason.IDLE_FOR_TOO_LONG);

        // then
        assertFalse(r);
    }

    @Test
    void scheduleToTerminate_remove() {
        // given
        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);

        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new FleetStateStats(
                        "", 0, FleetStateStats.State.active(), Collections.emptySet(), Collections.emptyMap()));

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "",
                "",
                null,
                null,
                false,
                false,
                0,
                1,
                1,
                0,
                1,
                true,
                false,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                noScaling);

        fleetCloud.setStats(new FleetStateStats(
                "",
                2,
                FleetStateStats.State.active(),
                new HashSet<>(Arrays.asList("z", "z1")),
                Collections.emptyMap()));

        // when
        boolean r = fleetCloud.scheduleToTerminate("z", false, EC2AgentTerminationReason.MAX_TOTAL_USES_EXHAUSTED);

        // then
        assertTrue(r);
        assertEquals(
                Collections.singletonMap("z", EC2AgentTerminationReason.MAX_TOTAL_USES_EXHAUSTED),
                fleetCloud.getInstanceIdsToTerminate());
    }

    @Test
    void scheduleToTerminate_upToZeroNodes() {
        // given
        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);

        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new FleetStateStats(
                        "", 0, FleetStateStats.State.active(), Collections.emptySet(), Collections.emptyMap()));

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "",
                "",
                null,
                null,
                false,
                false,
                0,
                0,
                1,
                0,
                1,
                true,
                false,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                noScaling);

        fleetCloud.setStats(new FleetStateStats(
                "",
                2,
                FleetStateStats.State.active(),
                new HashSet<>(Arrays.asList("z-1", "z-2")),
                Collections.emptyMap()));

        // when
        boolean r1 = fleetCloud.scheduleToTerminate("z-1", false, EC2AgentTerminationReason.IDLE_FOR_TOO_LONG);
        boolean r2 = fleetCloud.scheduleToTerminate("z-2", false, EC2AgentTerminationReason.IDLE_FOR_TOO_LONG);

        // then
        assertTrue(r1);
        assertTrue(r2);
        assertEquals(
                new HashMap<String, EC2AgentTerminationReason>() {
                    {
                        put("z-1", EC2AgentTerminationReason.IDLE_FOR_TOO_LONG);
                        put("z-2", EC2AgentTerminationReason.IDLE_FOR_TOO_LONG);
                    }
                },
                fleetCloud.getInstanceIdsToTerminate());
    }

    @Test
    void scheduleToTerminate_removeNoMoreMinIfCalledMultipleBeforeUpdate() {
        // given
        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);

        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new FleetStateStats(
                        "", 0, FleetStateStats.State.active(), Collections.emptySet(), Collections.emptyMap()));

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "",
                "",
                null,
                null,
                false,
                false,
                0,
                1,
                1,
                0,
                1,
                true,
                false,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                noScaling);

        fleetCloud.setStats(new FleetStateStats(
                "",
                3,
                FleetStateStats.State.active(),
                new HashSet<>(Arrays.asList("z1", "z2", "z3")),
                Collections.emptyMap()));

        // when
        boolean r1 = fleetCloud.scheduleToTerminate("z1", false, EC2AgentTerminationReason.IDLE_FOR_TOO_LONG);
        boolean r2 = fleetCloud.scheduleToTerminate("z2", false, EC2AgentTerminationReason.IDLE_FOR_TOO_LONG);
        boolean r3 = fleetCloud.scheduleToTerminate("z3", false, EC2AgentTerminationReason.IDLE_FOR_TOO_LONG);

        // then
        assertTrue(r1);
        assertTrue(r2);
        assertFalse(r3);
        assertEquals(
                new HashMap<String, EC2AgentTerminationReason>() {
                    {
                        put("z1", EC2AgentTerminationReason.IDLE_FOR_TOO_LONG);
                        put("z2", EC2AgentTerminationReason.IDLE_FOR_TOO_LONG);
                    }
                },
                fleetCloud.getInstanceIdsToTerminate());
    }

    @Test
    void update_shouldDoNothingIfNoTerminationOrProvisionAndFleetIsEmpty() {
        // given
        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);

        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new FleetStateStats(
                        "fleetId", 0, FleetStateStats.State.active(), Collections.emptySet(), Collections.emptyMap()));

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "fleetId",
                "",
                null,
                null,
                false,
                false,
                0,
                0,
                1,
                0,
                1,
                true,
                false,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                noScaling);

        // when
        FleetStateStats stats = fleetCloud.update();

        // then
        assertEquals(0, stats.getNumDesired());
        assertEquals(0, stats.getNumActive());
        assertEquals("fleetId", stats.getFleetId());
    }

    @Test
    void update_shouldIncreaseTargetCapacityWhenProvisioned() {
        // given
        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);

        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new FleetStateStats(
                        "fleetId", 0, FleetStateStats.State.active(), Collections.emptySet(), Collections.emptyMap()));

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "fleetId",
                "",
                null,
                null,
                false,
                false,
                0,
                0,
                10,
                0,
                1,
                true,
                false,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                noScaling);

        fleetCloud.setStats(new FleetStateStats(
                "", 0, FleetStateStats.State.active(), Collections.emptySet(), Collections.emptyMap()));

        fleetCloud.provision(new Cloud.CloudState(null, 0), 2);

        // when
        fleetCloud.update();

        // then
        verify(ec2Fleet).modify(anyString(), anyString(), anyString(), eq("fleetId"), eq(2), eq(0), eq(10));
    }

    @Test
    void update_shouldResetTerminateAndProvision() {
        // given
        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);

        final FleetStateStats currentState = new FleetStateStats(
                "fleetId", 5, FleetStateStats.State.active(), Collections.emptySet(), Collections.emptyMap());
        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(currentState);

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "fleetId",
                "",
                null,
                null,
                false,
                false,
                0,
                0,
                10,
                0,
                1,
                true,
                false,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                noScaling);

        fleetCloud.setStats(currentState);

        fleetCloud.provision(new Cloud.CloudState(null, 0), 2);
        fleetCloud.scheduleToTerminate("i-1", false, EC2AgentTerminationReason.IDLE_FOR_TOO_LONG);

        // when
        fleetCloud.update();

        // then
        verify(ec2Fleet).modify(anyString(), anyString(), anyString(), eq("fleetId"), eq(6), eq(0), eq(10));
        assertEquals(0, fleetCloud.getInstanceIdsToTerminate().size());
        assertEquals(0, fleetCloud.getToAdd());
    }

    @Test
    void update_shouldNotIncreaseMoreThenMax() {
        // given
        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);

        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new FleetStateStats(
                        "fleetId", 0, FleetStateStats.State.active(), Collections.emptySet(), Collections.emptyMap()));

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "fleetId",
                "",
                null,
                null,
                false,
                false,
                0,
                0,
                10,
                0,
                1,
                true,
                false,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                noScaling);

        fleetCloud.setStats(new FleetStateStats(
                "", 5, FleetStateStats.State.active(), Collections.emptySet(), Collections.emptyMap()));

        for (int i = 0; i < 10; i++) fleetCloud.provision(new Cloud.CloudState(null, 0), 1);
        for (int i = 0; i < 10; i++)
            fleetCloud.scheduleToTerminate("i-" + i, false, EC2AgentTerminationReason.IDLE_FOR_TOO_LONG);
        for (int i = 0; i < 10; i++) fleetCloud.provision(new Cloud.CloudState(null, 0), 1);

        // when
        fleetCloud.update();

        // then
        verify(ec2Fleet).modify(anyString(), anyString(), anyString(), eq("fleetId"), eq(0), eq(0), eq(10));
        assertEquals(0, fleetCloud.getInstanceIdsToTerminate().size());
        assertEquals(0, fleetCloud.getToAdd());
    }

    @Test
    void update_shouldNotCountScheduledToTerminateWhenScaleUp() {
        // given
        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);

        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new FleetStateStats(
                        "fleetId", 5, FleetStateStats.State.active(), Collections.emptySet(), Collections.emptyMap()));

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "fleetId",
                "",
                null,
                null,
                false,
                false,
                0,
                0,
                10,
                0,
                1,
                true,
                false,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                noScaling);

        fleetCloud.setStats(new FleetStateStats(
                "", 5, FleetStateStats.State.active(), Collections.emptySet(), Collections.emptyMap()));

        for (int i = 0; i < 10; i++) fleetCloud.provision(new Cloud.CloudState(null, 0), 1);
        for (int i = 0; i < 5; i++)
            fleetCloud.scheduleToTerminate("i-" + i, false, EC2AgentTerminationReason.IDLE_FOR_TOO_LONG);

        // when
        fleetCloud.update();

        // then
        verify(ec2Fleet).modify(anyString(), anyString(), anyString(), eq("fleetId"), eq(5), eq(0), eq(10));
        assertEquals(0, fleetCloud.getInstanceIdsToTerminate().size());
        assertEquals(0, fleetCloud.getToAdd());
    }

    @Test
    void update_shouldDecreaseTargetCapacityAndTerminateInstancesIfScheduled() {
        // given
        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);

        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new FleetStateStats(
                        "fleetId", 4, FleetStateStats.State.active(), Collections.emptySet(), Collections.emptyMap()));

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "fleetId",
                "",
                null,
                null,
                false,
                false,
                0,
                0,
                10,
                0,
                1,
                true,
                false,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                noScaling);

        fleetCloud.setStats(new FleetStateStats(
                "", 4, FleetStateStats.State.active(), Collections.emptySet(), Collections.emptyMap()));

        fleetCloud.scheduleToTerminate("i-1", false, EC2AgentTerminationReason.IDLE_FOR_TOO_LONG);
        fleetCloud.scheduleToTerminate("i-2", false, EC2AgentTerminationReason.IDLE_FOR_TOO_LONG);

        // when
        fleetCloud.update();

        // then
        verify(ec2Fleet).modify(anyString(), anyString(), anyString(), eq("fleetId"), eq(2), eq(0), eq(10));
        verify(ec2Api).terminateInstances(amazonEC2, new HashSet<>(Arrays.asList("i-1", "i-2")));
    }

    @Test
    void update_shouldAddNodeIfAnyNewDescribed() throws IOException {
        // given
        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);

        final Instance instance =
                Instance.builder().publicIpAddress("p-ip").instanceId("i-0").build();

        final HashMap<String, Instance> instanceIdMap = new HashMap<>();
        instanceIdMap.put("i-0", instance);

        when(ec2Api.describeInstances(any(Ec2Client.class), any(Set.class))).thenReturn(instanceIdMap);

        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new FleetStateStats(
                        "fleetId",
                        0,
                        FleetStateStats.State.active(),
                        Collections.singleton("i-0"),
                        Collections.emptyMap()));

        mockNodeCreatingPart();

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "fleetId",
                "",
                null,
                Mockito.mock(ComputerConnector.class),
                false,
                false,
                0,
                0,
                1,
                0,
                1,
                false,
                false,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                noScaling);

        ArgumentCaptor<Node> nodeCaptor = ArgumentCaptor.forClass(Node.class);
        doNothing().when(jenkins).addNode(nodeCaptor.capture());

        // when
        FleetStateStats stats = fleetCloud.update();

        // then
        assertEquals(0, stats.getNumDesired());
        assertEquals(1, stats.getNumActive());
        assertEquals("fleetId", stats.getFleetId());

        // and
        Node actualFleetNode = nodeCaptor.getValue();
        assertEquals(Node.Mode.NORMAL, actualFleetNode.getMode());
    }

    @Test
    void update_shouldNotFailForExistingNodeWhenLabelStringIsNull() throws IOException {
        // given
        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);

        final HashMap<String, Instance> instanceIdMap = new HashMap<>();
        instanceIdMap.put("i-0", Instance.builder().instanceId("i-0").build());
        when(ec2Api.describeInstances(any(Ec2Client.class), any(Set.class))).thenReturn(instanceIdMap);

        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new FleetStateStats(
                        "fleetId",
                        1,
                        FleetStateStats.State.active(),
                        Collections.singleton("i-0"),
                        Collections.emptyMap()));

        // labelString is optional in JCasC and may be null
        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "fleetId",
                null,
                null,
                Mockito.mock(ComputerConnector.class),
                false,
                false,
                0,
                0,
                1,
                0,
                1,
                false,
                false,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                noScaling);

        final EC2FleetNode node = mock(EC2FleetNode.class);
        when(node.getNodeName()).thenReturn("i-0");
        when(node.getCloud()).thenReturn(fleetCloud);
        when(node.getLabelString()).thenReturn("");
        when(jenkins.getNodes()).thenReturn(Collections.singletonList(node));
        when(jenkins.getNode("i-0")).thenReturn(node);

        // when
        FleetStateStats stats = fleetCloud.update();

        // then
        assertEquals(1, stats.getNumActive());
        verify(node, never()).setLabelString(any());

        // a node that still has an old label gets it cleared
        when(node.getLabelString()).thenReturn("old");
        fleetCloud.update();
        verify(node).setLabelString("");
    }

    @Test
    void update_shouldTagNewNodesBeforeAdding() throws IOException {
        // given
        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);

        final Instance instance1 =
                Instance.builder().publicIpAddress("p-ip").instanceId("i-0").build();
        final Instance instance2 =
                Instance.builder().publicIpAddress("p-ip").instanceId("i-1").build();
        final HashMap<String, Instance> instanceIdMap = new HashMap<>();
        instanceIdMap.put("i-0", instance1);
        instanceIdMap.put("i-1", instance2);

        when(ec2Api.describeInstances(any(Ec2Client.class), any(Set.class))).thenReturn(instanceIdMap);

        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new FleetStateStats(
                        "fleetId",
                        0,
                        FleetStateStats.State.active(),
                        new HashSet<>(Arrays.asList("i-0", "i-1")),
                        Collections.emptyMap()));

        mockNodeCreatingPart();

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "fleetId",
                "",
                null,
                Mockito.mock(ComputerConnector.class),
                false,
                false,
                0,
                0,
                2,
                0,
                1,
                false,
                false,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                noScaling);

        ArgumentCaptor<Node> nodeCaptor = ArgumentCaptor.forClass(Node.class);
        doNothing().when(jenkins).addNode(nodeCaptor.capture());

        // when
        fleetCloud.update();

        // then
        verify(ec2Api)
                .tagInstances(
                        amazonEC2,
                        new HashSet<>(Arrays.asList("i-0", "i-1")),
                        "ec2-fleet-plugin:cloud-name",
                        "TestCloud");
        Node actualFleetNode = nodeCaptor.getValue();
        assertEquals(Node.Mode.NORMAL, actualFleetNode.getMode());
    }

    @Test
    void update_whenAddNewAgentFailsForOneInstance_shouldStillAddRemainingInstances() throws IOException {
        // given
        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);

        final Instance instance1 =
                Instance.builder().publicIpAddress("p-ip").instanceId("i-0").build();
        final Instance instance2 =
                Instance.builder().publicIpAddress("p-ip").instanceId("i-1").build();
        final HashMap<String, Instance> instanceIdMap = new HashMap<>();
        instanceIdMap.put("i-0", instance1);
        instanceIdMap.put("i-1", instance2);

        when(ec2Api.describeInstances(any(Ec2Client.class), any(Set.class))).thenReturn(instanceIdMap);

        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new FleetStateStats(
                        "fleetId",
                        0,
                        FleetStateStats.State.active(),
                        new HashSet<>(Arrays.asList("i-0", "i-1")),
                        Collections.emptyMap()));

        mockNodeCreatingPart();

        // simulate a failure adding node "i-0" to Jenkins, unrelated to node "i-1"
        doThrow(new RuntimeException("boom"))
                .when(jenkins)
                .addNode(argThat(n -> n != null && "i-0".equals(n.getNodeName())));
        doNothing().when(jenkins).addNode(argThat(n -> n != null && "i-1".equals(n.getNodeName())));

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "fleetId",
                "",
                null,
                Mockito.mock(ComputerConnector.class),
                false,
                false,
                0,
                0,
                2,
                0,
                1,
                false,
                false,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                noScaling);

        // when
        fleetCloud.update();

        // then - the failure adding "i-0" doesn't prevent "i-1" from being added
        verify(jenkins).addNode(argThat(n -> n != null && "i-1".equals(n.getNodeName())));
    }

    @Test
    void update_shouldTagNewNodesBeforeAddingWithFleetName() throws IOException {
        // given
        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);

        final Instance instance1 =
                Instance.builder().publicIpAddress("p-ip").instanceId("i-0").build();
        final HashMap<String, Instance> instanceIdMap = new HashMap<>();
        instanceIdMap.put("i-0", instance1);

        when(ec2Api.describeInstances(any(Ec2Client.class), any(Set.class))).thenReturn(instanceIdMap);

        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new FleetStateStats(
                        "fleetId",
                        0,
                        FleetStateStats.State.active(),
                        Collections.singleton("i-0"),
                        Collections.emptyMap()));

        mockNodeCreatingPart();

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "my-fleet",
                "credId",
                null,
                "region",
                "",
                "fleetId",
                "",
                null,
                Mockito.mock(ComputerConnector.class),
                false,
                false,
                0,
                0,
                1,
                0,
                1,
                false,
                false,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                noScaling);

        ArgumentCaptor<Node> nodeCaptor = ArgumentCaptor.forClass(Node.class);
        doNothing().when(jenkins).addNode(nodeCaptor.capture());

        // when
        fleetCloud.update();

        // then
        verify(ec2Api).tagInstances(amazonEC2, Collections.singleton("i-0"), "ec2-fleet-plugin:cloud-name", "my-fleet");
        Node actualFleetNode = nodeCaptor.getValue();
        assertEquals(Node.Mode.NORMAL, actualFleetNode.getMode());
    }

    @Test
    void update_givenFailedTaggingShouldIgnoreExceptionAndAddNode() throws IOException {
        // given
        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);
        doThrow(new UnsupportedOperationException("testexception"))
                .when(ec2Api)
                .tagInstances(any(Ec2Client.class), any(Set.class), anyString(), anyString());

        final Instance instance =
                Instance.builder().publicIpAddress("p-ip").instanceId("i-0").build();

        final HashMap<String, Instance> instanceIdMap = new HashMap<>();
        instanceIdMap.put("i-0", instance);

        when(ec2Api.describeInstances(any(Ec2Client.class), any(Set.class))).thenReturn(instanceIdMap);

        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new FleetStateStats(
                        "fleetId",
                        0,
                        FleetStateStats.State.active(),
                        Collections.singleton("i-0"),
                        Collections.emptyMap()));

        mockNodeCreatingPart();

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "fleetId",
                "",
                null,
                Mockito.mock(ComputerConnector.class),
                false,
                false,
                0,
                0,
                1,
                0,
                1,
                false,
                false,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                noScaling);

        ArgumentCaptor<Node> nodeCaptor = ArgumentCaptor.forClass(Node.class);
        doNothing().when(jenkins).addNode(nodeCaptor.capture());

        // when
        fleetCloud.update();

        // then
        verify(ec2Api)
                .tagInstances(amazonEC2, Collections.singleton("i-0"), "ec2-fleet-plugin:cloud-name", "TestCloud");
        Node actualFleetNode = nodeCaptor.getValue();
        assertEquals(Node.Mode.NORMAL, actualFleetNode.getMode());
    }

    @Test
    void update_shouldAddNodeIfAnyNewDescribed_restrictUsage() throws IOException {
        // given
        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);

        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new FleetStateStats(
                        "fleetId",
                        0,
                        FleetStateStats.State.active(),
                        Collections.singleton("i-0"),
                        Collections.emptyMap()));

        final Instance instance =
                Instance.builder().publicIpAddress("p-ip").instanceId("i-0").build();
        final HashMap<String, Instance> instanceIdMap = new HashMap<>();
        instanceIdMap.put("i-0", instance);

        when(ec2Api.describeInstances(any(Ec2Client.class), any(Set.class))).thenReturn(instanceIdMap);

        mockNodeCreatingPart();

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "fleetId",
                "",
                null,
                Mockito.mock(ComputerConnector.class),
                false,
                false,
                0,
                0,
                1,
                0,
                1,
                false,
                true,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                noScaling);

        ArgumentCaptor<Node> nodeCaptor = ArgumentCaptor.forClass(Node.class);
        doNothing().when(jenkins).addNode(nodeCaptor.capture());

        // when
        FleetStateStats stats = fleetCloud.update();

        // then
        assertEquals(0, stats.getNumDesired());
        assertEquals(1, stats.getNumActive());
        assertEquals("fleetId", stats.getFleetId());

        // and
        Node actualFleetNode = nodeCaptor.getValue();
        assertEquals(Node.Mode.EXCLUSIVE, actualFleetNode.getMode());
    }

    @Test
    void update_shouldAddNodeWithNumExecutors_whenWeightProvidedButNotEnabled() throws IOException {
        // given
        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);

        final String instanceType = "t";
        final Instance instance = Instance.builder()
                .publicIpAddress("p-ip")
                .instanceType(instanceType)
                .instanceId("i-0")
                .build();
        final HashMap<String, Instance> instanceIdMap = new HashMap<>();
        instanceIdMap.put("i-0", instance);

        when(ec2Api.describeInstances(any(Ec2Client.class), any(Set.class))).thenReturn(instanceIdMap);

        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new FleetStateStats(
                        "fleetId",
                        0,
                        FleetStateStats.State.active(),
                        Collections.singleton("i-0"),
                        Collections.singletonMap(instanceType, 1.1)));

        mockNodeCreatingPart();

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "fleetId",
                "",
                null,
                Mockito.mock(ComputerConnector.class),
                false,
                false,
                0,
                0,
                1,
                0,
                1,
                false,
                true,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                noScaling);

        ArgumentCaptor<Node> nodeCaptor = ArgumentCaptor.forClass(Node.class);
        doNothing().when(jenkins).addNode(nodeCaptor.capture());

        // when
        fleetCloud.update();

        // then
        Node actualFleetNode = nodeCaptor.getValue();
        assertEquals(1, actualFleetNode.getNumExecutors());
    }

    @Test
    void update_givenManuallyUpdatedFleetShouldCorrectLocalTargetCapacityToKeepZeroOrPositive() throws IOException {
        // given
        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);

        when(ec2Api.describeInstances(any(Ec2Client.class), any(Set.class))).thenReturn(Collections.emptyMap());

        final FleetStateStats initState = new FleetStateStats(
                "fleetId",
                0,
                FleetStateStats.State.active(),
                new HashSet<>(Arrays.asList("i-0", "i-1")),
                Collections.emptyMap());
        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(initState);

        mockNodeCreatingPart();

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "fleetId",
                "",
                null,
                Mockito.mock(ComputerConnector.class),
                false,
                false,
                0,
                0,
                10,
                0,
                1,
                false,
                true,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                noScaling);
        fleetCloud.setStats(initState);

        doNothing().when(jenkins).addNode(any(Node.class));

        fleetCloud.scheduleToTerminate("i-0", false, EC2AgentTerminationReason.IDLE_FOR_TOO_LONG);
        fleetCloud.scheduleToTerminate("i-1", false, EC2AgentTerminationReason.IDLE_FOR_TOO_LONG);

        // when
        fleetCloud.update();

        // then
        // should reset list to empty
        verify(ec2Fleet).modify(anyString(), anyString(), anyString(), anyString(), anyInt(), anyInt(), anyInt());
        assertEquals(0, fleetCloud.getPlannedNodesCache().size());
    }

    @Test
    void update_shouldTrimPlannedNodesIfExceedTargetCapacity() throws IOException {
        // given
        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);

        when(ec2Api.describeInstances(any(Ec2Client.class), any(Set.class))).thenReturn(Collections.emptyMap());

        final FleetStateStats initState = new FleetStateStats(
                "fleetId", 0, FleetStateStats.State.active(), Collections.emptySet(), Collections.emptyMap());
        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(initState);

        mockNodeCreatingPart();

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "fleetId",
                "",
                null,
                Mockito.mock(ComputerConnector.class),
                false,
                false,
                0,
                0,
                10,
                0,
                1,
                false,
                true,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                noScaling);
        fleetCloud.setStats(initState);

        doNothing().when(jenkins).addNode(any(Node.class));

        // when
        Collection<NodeProvisioner.PlannedNode> plannedNodes = fleetCloud.provision(new Cloud.CloudState(null, 0), 10);
        assertEquals(10, plannedNodes.size());
        for (NodeProvisioner.PlannedNode plannedNode : plannedNodes) {
            assertFalse(plannedNode.future.isCancelled());
        }

        // try to modify and reset to add
        fleetCloud.update();
        // reset to old empty state
        fleetCloud.setStats(initState);
        fleetCloud.update();

        // then
        // should reset list to empty
        assertEquals(0, fleetCloud.getPlannedNodesCache().size());
        // make sure all trimmed planned nodes were cancelled
        assertEquals(10, plannedNodes.size());
        for (NodeProvisioner.PlannedNode plannedNode : plannedNodes) {
            assertTrue(plannedNode.future.isCancelled(), "Planned node should be cancelled");
        }
    }

    @Test
    void update_shouldCancelStrandedPlannedNodesWhenFleetSettlesWithoutThem() throws IOException {
        // given
        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);

        final Map<String, Instance> described = new HashMap<>();
        described.put("i-0", Instance.builder().instanceId("i-0").build());
        described.put("i-1", Instance.builder().instanceId("i-1").build());
        when(ec2Api.describeInstances(any(Ec2Client.class), any(Set.class))).thenReturn(described);

        // AWS reports the same settled state before and after the scale-up attempt: the extra
        // instance requested by provision was reclaimed before it could register with Jenkins
        final FleetStateStats settledState = new FleetStateStats(
                "fleetId",
                2,
                FleetStateStats.State.active(),
                new HashSet<>(Arrays.asList("i-0", "i-1")),
                Collections.emptyMap());
        when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString())).thenReturn(settledState);

        mockNodeCreatingPart();

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "fleetId",
                "",
                null,
                Mockito.mock(ComputerConnector.class),
                false,
                false,
                0,
                0,
                10,
                0,
                1,
                false,
                true,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                noScaling);
        fleetCloud.setStats(settledState);

        // both fleet instances are already registered as Jenkins nodes, so the planned node
        // cannot be adopted by addNewAgent
        final EC2FleetNode node0 = mock(EC2FleetNode.class);
        when(node0.getNodeName()).thenReturn("i-0");
        when(node0.getCloudName()).thenReturn("TestCloud");
        when(node0.getCloud()).thenReturn(fleetCloud);
        final EC2FleetNode node1 = mock(EC2FleetNode.class);
        when(node1.getNodeName()).thenReturn("i-1");
        when(node1.getCloudName()).thenReturn("TestCloud");
        when(node1.getCloud()).thenReturn(fleetCloud);
        when(jenkins.getNodes()).thenReturn(Arrays.asList(node0, node1));

        doNothing().when(jenkins).addNode(any(Node.class));

        // when
        final Collection<NodeProvisioner.PlannedNode> plannedNodes =
                fleetCloud.provision(new Cloud.CloudState(null, 0), 1);
        assertEquals(1, plannedNodes.size());

        // scale-up cycle: target capacity is raised to 3, the planned node is legitimately waiting
        // for its instance and must survive
        fleetCloud.update();
        assertEquals(1, fleetCloud.getPlannedNodesCache().size());

        // next cycle the fleet settled back at 2 active == 2 desired: the planned node's instance
        // will never arrive and its scheduled timeout was already cancelled after scaling
        fleetCloud.update();

        // then
        assertEquals(0, fleetCloud.getPlannedNodesCache().size());
        for (NodeProvisioner.PlannedNode plannedNode : plannedNodes) {
            assertTrue(plannedNode.future.isCancelled(), "Stranded planned node should be cancelled");
        }
    }

    @Test
    void update_shouldTrimPlannedNodesBasedOnUpdatedTargetCapacityIfProvisionCalledInBetween() throws IOException {
        // given
        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);

        when(ec2Api.describeInstances(any(Ec2Client.class), any(Set.class))).thenReturn(Collections.emptyMap());

        final FleetStateStats initState = new FleetStateStats(
                "fleetId", 0, FleetStateStats.State.active(), Collections.emptySet(), Collections.emptyMap());
        when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(initState);

        mockNodeCreatingPart();

        final EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "fleetId",
                "",
                null,
                Mockito.mock(ComputerConnector.class),
                false,
                false,
                0,
                0,
                10,
                0,
                1,
                false,
                true,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                noScaling);
        fleetCloud.setStats(initState);

        doNothing().when(jenkins).addNode(any(Node.class));

        fleetCloud.provision(new Cloud.CloudState(null, 0), 1);

        // intercept modify operation to emulate call of provision during update method
        doAnswer(invocation -> {
                    fleetCloud.provision(new Cloud.CloudState(null, 0), 1);
                    return null;
                })
                .when(ec2Fleet)
                .modify(anyString(), anyString(), anyString(), anyString(), anyInt(), anyInt(), anyInt());

        // when
        fleetCloud.update();

        // then
        // should be two, planned one added before update another during update
        assertEquals(2, fleetCloud.getPlannedNodesCache().size());
    }

    @Test
    void provision_shouldCancelAndRemoveScheduledFutureWhenPlannedNodeFutureIsCancelled() throws IOException {
        // given
        final FleetStateStats initState = new FleetStateStats(
                "fleetId", 0, FleetStateStats.State.active(), Collections.emptySet(), Collections.emptyMap());

        final EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "fleetId",
                "",
                null,
                Mockito.mock(ComputerConnector.class),
                false,
                false,
                0,
                0,
                10,
                0,
                1,
                false,
                true,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                noScaling);
        fleetCloud.setStats(initState);

        final NodeProvisioner.PlannedNode plannedNode =
                fleetCloud.provision(new Cloud.CloudState(null, 0), 1).iterator().next();
        final ScheduledFuture<?> scheduledFuture = fleetCloud.getPlannedNodeScheduledFutures().get(0);

        // when
        plannedNode.future.cancel(true);

        // then
        assertTrue(scheduledFuture.isCancelled());
        assertFalse(fleetCloud.getPlannedNodeScheduledFutures().contains(scheduledFuture));
    }

    @Test
    void provision_shouldNotRemoveScheduledFutureWhenPlannedNodeFutureCompletesNormally() throws IOException {
        // given
        final FleetStateStats initState = new FleetStateStats(
                "fleetId", 0, FleetStateStats.State.active(), Collections.emptySet(), Collections.emptyMap());

        final EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "fleetId",
                "",
                null,
                Mockito.mock(ComputerConnector.class),
                false,
                false,
                0,
                0,
                10,
                0,
                1,
                false,
                true,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                noScaling);
        fleetCloud.setStats(initState);

        final NodeProvisioner.PlannedNode plannedNode =
                fleetCloud.provision(new Cloud.CloudState(null, 0), 1).iterator().next();
        final ScheduledFuture<?> scheduledFuture = fleetCloud.getPlannedNodeScheduledFutures().get(0);

        // when
        // same completion path the scaling-timeout task itself uses once it fires
        ((CompletableFuture<Node>) plannedNode.future).complete(null);

        // then
        assertFalse(scheduledFuture.isCancelled());
        assertTrue(fleetCloud.getPlannedNodeScheduledFutures().contains(scheduledFuture));
    }

    @Test
    void update_shouldRemoveScheduledFutureForPlannedNodeCancelledDuringConcurrentProvision() throws IOException {
        // given
        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);

        final Map<String, Instance> described = new HashMap<>();
        described.put("i-0", Instance.builder().instanceId("i-0").build());
        described.put("i-1", Instance.builder().instanceId("i-1").build());

        // fleet already carries two registered instances but now wants zero: everything
        // planned this cycle, including one injected mid-update, must be trimmed away
        final FleetStateStats settledState = new FleetStateStats(
                "fleetId",
                0,
                FleetStateStats.State.active(),
                new HashSet<>(Arrays.asList("i-0", "i-1")),
                Collections.emptyMap());
        when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString())).thenReturn(settledState);

        mockNodeCreatingPart();

        final EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "fleetId",
                "",
                null,
                Mockito.mock(ComputerConnector.class),
                false,
                false,
                0,
                0,
                10,
                0,
                1,
                false,
                true,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                noScaling);
        fleetCloud.setStats(settledState);

        final EC2FleetNode node0 = mock(EC2FleetNode.class);
        when(node0.getNodeName()).thenReturn("i-0");
        when(node0.getCloudName()).thenReturn("TestCloud");
        when(node0.getCloud()).thenReturn(fleetCloud);
        final EC2FleetNode node1 = mock(EC2FleetNode.class);
        when(node1.getNodeName()).thenReturn("i-1");
        when(node1.getCloudName()).thenReturn("TestCloud");
        when(node1.getCloud()).thenReturn(fleetCloud);
        when(jenkins.getNodes()).thenReturn(Arrays.asList(node0, node1));

        doNothing().when(jenkins).addNode(any(Node.class));

        final NodeProvisioner.PlannedNode nodeA =
                fleetCloud.provision(new Cloud.CloudState(null, 0), 1).iterator().next();

        final ArrayList<ScheduledFuture<?>> scheduledFutures = fleetCloud.getPlannedNodeScheduledFutures();

        // emulate a second, concurrent provision() call landing during update()'s unsynchronized
        // updateByState() window, same technique as
        // update_shouldTrimPlannedNodesBasedOnUpdatedTargetCapacityIfProvisionCalledInBetween,
        // but hooked on describeInstances since modify() is not called on every update() cycle
        final List<NodeProvisioner.PlannedNode> injected = new ArrayList<>();
        final ScheduledFuture<?>[] scheduledFutureBHolder = new ScheduledFuture<?>[1];
        doAnswer(invocation -> {
                    injected.addAll(fleetCloud.provision(new Cloud.CloudState(null, 0), 1));
                    scheduledFutureBHolder[0] = scheduledFutures.get(scheduledFutures.size() - 1);
                    return described;
                })
                .when(ec2Api)
                .describeInstances(any(Ec2Client.class), any(Set.class));

        // when
        fleetCloud.update();

        // then
        assertEquals(1, injected.size());
        final NodeProvisioner.PlannedNode nodeB = injected.get(0);
        final ScheduledFuture<?> scheduledFutureB = scheduledFutureBHolder[0];

        assertEquals(0, fleetCloud.getPlannedNodesCache().size());
        assertTrue(nodeA.future.isCancelled());
        assertTrue(nodeB.future.isCancelled());
        assertTrue(scheduledFutureB.isCancelled());
        assertFalse(scheduledFutures.contains(scheduledFutureB));
        assertTrue(scheduledFutures.isEmpty());
    }

    @Test
    void update_shouldUpdateStateWithFleetTargetCapacityPlusToAdd() throws IOException {
        // given
        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);

        final String instanceType = "t";
        final Instance instance = Instance.builder()
                .publicIpAddress("p-ip")
                .instanceType(instanceType)
                .instanceId("i-0")
                .build();
        final HashMap<String, Instance> instanceIdMap = new HashMap<>();
        instanceIdMap.put("i-0", instance);

        when(ec2Api.describeInstances(any(Ec2Client.class), any(Set.class))).thenReturn(instanceIdMap);

        final FleetStateStats initState = new FleetStateStats(
                "fleetId", 5, FleetStateStats.State.active(), Collections.emptySet(), Collections.emptyMap());
        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(initState);

        mockNodeCreatingPart();

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "fleetId",
                "",
                null,
                Mockito.mock(ComputerConnector.class),
                false,
                false,
                0,
                0,
                10,
                0,
                1,
                false,
                true,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                noScaling);
        fleetCloud.setStats(initState);

        doNothing().when(jenkins).addNode(any(Node.class));

        fleetCloud.provision(new Cloud.CloudState(null, 0), 2);

        // when
        fleetCloud.update();

        // then
        assertEquals(7, fleetCloud.getStats().getNumDesired());
    }

    /**
     * See {@link EC2FleetCloudTest#update_shouldUpdateStateWithFleetTargetCapacityPlusToAdd()}
     */
    @Test
    void update_shouldUpdateStateWithFleetTargetCapacityMinusToTerminate() throws IOException {
        // given
        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);

        final String instanceType = "t";
        final Instance instance = Instance.builder()
                .publicIpAddress("p-ip")
                .instanceType(instanceType)
                .instanceId("i-0")
                .build();

        final HashMap<String, Instance> instanceIdMap = new HashMap<>();
        instanceIdMap.put("i-0", instance);

        when(ec2Api.describeInstances(any(Ec2Client.class), any(Set.class))).thenReturn(instanceIdMap);

        final FleetStateStats initState = new FleetStateStats(
                "fleetId", 5, FleetStateStats.State.active(), Collections.singleton("i-0"), Collections.emptyMap());
        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(initState);

        mockNodeCreatingPart();

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "fleetId",
                "",
                null,
                Mockito.mock(ComputerConnector.class),
                false,
                false,
                0,
                0,
                10,
                0,
                1,
                false,
                true,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                noScaling);
        fleetCloud.setStats(initState);

        doNothing().when(jenkins).addNode(any(Node.class));

        fleetCloud.scheduleToTerminate("i-0", false, EC2AgentTerminationReason.IDLE_FOR_TOO_LONG);

        // when
        fleetCloud.update();

        // then
        assertEquals(4, fleetCloud.getStats().getNumDesired());
    }

    /**
     * For context, see https://github.com/jenkinsci/ec2-fleet-plugin/issues/363
     */
    @Test
    void update_shouldTerminateIdleOrNullInstancesOnly() {
        // given
        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);
        when(ec2Api.describeInstances(any(Ec2Client.class), any(Set.class)))
                .thenReturn(new HashMap<String, Instance>() {
                    {
                        put(
                                "i-1",
                                Instance.builder()
                                        .publicIpAddress("p-ip")
                                        .instanceId("i-1")
                                        .build());
                        put(
                                "i-2",
                                Instance.builder()
                                        .publicIpAddress("p-ip")
                                        .instanceId("i-2")
                                        .build());
                        put(
                                "i-3",
                                Instance.builder()
                                        .publicIpAddress("p-ip")
                                        .instanceId("i-3")
                                        .build());
                    }
                });
        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new FleetStateStats(
                        "fleetId",
                        0,
                        FleetStateStats.State.active(),
                        new HashSet<>(Arrays.asList("i-1", "i-2", "i-3")),
                        Collections.emptyMap()));
        mockNodeCreatingPart();

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "fleetId",
                "",
                null,
                Mockito.mock(ComputerConnector.class),
                false,
                false,
                0,
                0,
                2,
                0,
                1,
                false,
                false,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                noScaling);

        when(jenkins.getComputer("i-1")).thenReturn(idleComputer);
        when(jenkins.getComputer("i-2")).thenReturn(busyComputer);
        when(jenkins.getComputer("i-3")).thenReturn(null);

        // when
        fleetCloud.scheduleToTerminate("i-1", false, EC2AgentTerminationReason.IDLE_FOR_TOO_LONG);
        fleetCloud.scheduleToTerminate("i-2", true, EC2AgentTerminationReason.MAX_TOTAL_USES_EXHAUSTED);
        fleetCloud.scheduleToTerminate("i-3", false, EC2AgentTerminationReason.AGENT_DELETED);

        // then - verify both instances were scheduled for termination
        assertEquals(
                new HashSet<>(Arrays.asList("i-1", "i-2", "i-3")),
                fleetCloud.getInstanceIdsToTerminate().keySet());

        // when
        fleetCloud.update();

        // then - i-2 remains scheduled for termination, for next update cycle as it is busy
        verify(ec2Api).terminateInstances(amazonEC2, new HashSet<>(Arrays.asList("i-1", "i-3")));
        assertEquals(
                new HashSet<>(Arrays.asList("i-2")),
                fleetCloud.getInstanceIdsToTerminate().keySet());
    }

    // issue#436: accepting-tasks computer must not be terminated, even if isIdle() is true.
    @Test
    void update_shouldNotTerminate_whenComputerIsAcceptingTasks() {
        // given
        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);
        when(ec2Api.describeInstances(any(Ec2Client.class), any(Set.class)))
                .thenReturn(new HashMap<String, Instance>() {
                    {
                        put(
                                "i-1",
                                Instance.builder()
                                        .publicIpAddress("p-ip")
                                        .instanceId("i-1")
                                        .build());
                    }
                });
        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new FleetStateStats(
                        "fleetId",
                        1,
                        FleetStateStats.State.active(),
                        Collections.singleton("i-1"),
                        Collections.emptyMap()));

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "fleetId",
                "",
                null,
                Mockito.mock(ComputerConnector.class),
                false,
                false,
                0,
                0,
                2,
                0,
                1,
                false,
                false,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                noScaling);

        final EC2FleetNodeComputer acceptingComputer = mock(EC2FleetNodeComputer.class);
        when(acceptingComputer.isIdle()).thenReturn(true);
        when(acceptingComputer.countBusy()).thenReturn(0);
        when(acceptingComputer.isAcceptingTasks()).thenReturn(true);
        when(jenkins.getComputer("i-1")).thenReturn(acceptingComputer);

        fleetCloud.scheduleToTerminate("i-1", false, EC2AgentTerminationReason.IDLE_FOR_TOO_LONG);

        // when
        fleetCloud.update();

        // then - no AWS terminate fired; instance stays in the map for next cycle
        verify(ec2Api, never()).terminateInstances(any(Ec2Client.class), any(Set.class));
        assertEquals(
                Collections.singleton("i-1"),
                fleetCloud.getInstanceIdsToTerminate().keySet());
    }

    // issue#586: a Jenkins node that still exists must not be terminated just because its computer cannot be found.
    @Test
    void update_shouldNotTerminate_whenNodeExistsButComputerIsMissing() {
        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);
        when(ec2Api.describeInstances(any(Ec2Client.class), any(Set.class)))
                .thenReturn(new HashMap<String, Instance>() {
                    {
                        put(
                                "i-1",
                                Instance.builder()
                                        .publicIpAddress("p-ip")
                                        .instanceId("i-1")
                                        .build());
                    }
                });
        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new FleetStateStats(
                        "fleetId",
                        1,
                        FleetStateStats.State.active(),
                        Collections.singleton("i-1"),
                        Collections.emptyMap()));

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "fleetId",
                "",
                null,
                Mockito.mock(ComputerConnector.class),
                false,
                false,
                0,
                0,
                2,
                0,
                1,
                false,
                false,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                noScaling);

        when(jenkins.getComputer("i-1")).thenReturn(null);
        when(jenkins.getNode("i-1")).thenReturn(mock(Node.class));

        fleetCloud.scheduleToTerminate("i-1", false, EC2AgentTerminationReason.IDLE_FOR_TOO_LONG);

        fleetCloud.update();

        verify(ec2Api, never()).terminateInstances(any(Ec2Client.class), any(Set.class));
        assertEquals(
                Collections.singleton("i-1"),
                fleetCloud.getInstanceIdsToTerminate().keySet());
    }

    // issue#586: an assigned executable must block termination even if isIdle()/countBusy() still say idle.
    @Test
    void update_shouldNotTerminate_whenExecutorHasExecutableButComputerLooksIdle() {
        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);
        when(ec2Api.describeInstances(any(Ec2Client.class), any(Set.class)))
                .thenReturn(new HashMap<String, Instance>() {
                    {
                        put(
                                "i-1",
                                Instance.builder()
                                        .publicIpAddress("p-ip")
                                        .instanceId("i-1")
                                        .build());
                    }
                });
        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new FleetStateStats(
                        "fleetId",
                        1,
                        FleetStateStats.State.active(),
                        Collections.singleton("i-1"),
                        Collections.emptyMap()));

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "fleetId",
                "",
                null,
                Mockito.mock(ComputerConnector.class),
                false,
                false,
                0,
                0,
                2,
                0,
                1,
                false,
                false,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                noScaling);

        final Executor executor = mock(Executor.class);
        when(executor.getCurrentExecutable()).thenReturn(mock(Queue.Executable.class));
        final EC2FleetNodeComputer assignedComputer = mock(EC2FleetNodeComputer.class);
        when(assignedComputer.isIdle()).thenReturn(true);
        when(assignedComputer.countBusy()).thenReturn(0);
        when(assignedComputer.isAcceptingTasks()).thenReturn(false);
        when(assignedComputer.getAllExecutors()).thenReturn(Collections.singletonList(executor));
        when(jenkins.getComputer("i-1")).thenReturn(assignedComputer);

        fleetCloud.scheduleToTerminate("i-1", false, EC2AgentTerminationReason.IDLE_FOR_TOO_LONG);

        fleetCloud.update();

        verify(ec2Api, never()).terminateInstances(any(Ec2Client.class), any(Set.class));
        assertEquals(
                Collections.singleton("i-1"),
                fleetCloud.getInstanceIdsToTerminate().keySet());
    }

    // issue#436: defense-in-depth against a partial mock where isIdle() disagrees with countBusy().
    @Test
    void update_shouldNotTerminate_whenCountBusyGreaterThanZero() {
        // given
        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);
        when(ec2Api.describeInstances(any(Ec2Client.class), any(Set.class)))
                .thenReturn(new HashMap<String, Instance>() {
                    {
                        put(
                                "i-1",
                                Instance.builder()
                                        .publicIpAddress("p-ip")
                                        .instanceId("i-1")
                                        .build());
                    }
                });
        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new FleetStateStats(
                        "fleetId",
                        1,
                        FleetStateStats.State.active(),
                        Collections.singleton("i-1"),
                        Collections.emptyMap()));

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "fleetId",
                "",
                null,
                Mockito.mock(ComputerConnector.class),
                false,
                false,
                0,
                0,
                2,
                0,
                1,
                false,
                false,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                noScaling);

        final EC2FleetNodeComputer busyByCount = mock(EC2FleetNodeComputer.class);
        when(busyByCount.isIdle()).thenReturn(true);
        when(busyByCount.countBusy()).thenReturn(1);
        when(busyByCount.isAcceptingTasks()).thenReturn(false);
        when(jenkins.getComputer("i-1")).thenReturn(busyByCount);

        fleetCloud.scheduleToTerminate("i-1", false, EC2AgentTerminationReason.IDLE_FOR_TOO_LONG);

        // when
        fleetCloud.update();

        // then
        verify(ec2Api, never()).terminateInstances(any(Ec2Client.class), any(Set.class));
        assertEquals(
                Collections.singleton("i-1"),
                fleetCloud.getInstanceIdsToTerminate().keySet());
    }

    // issue#436: idle at first-pass filter, busy by the under-lock re-verify — must be dropped, not terminated.
    @Test
    void update_shouldDropInstance_whenBecomesBusyUnderLock() {
        // given
        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);
        when(ec2Api.describeInstances(any(Ec2Client.class), any(Set.class)))
                .thenReturn(new HashMap<String, Instance>() {
                    {
                        put(
                                "i-1",
                                Instance.builder()
                                        .publicIpAddress("p-ip")
                                        .instanceId("i-1")
                                        .build());
                    }
                });
        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new FleetStateStats(
                        "fleetId",
                        1,
                        FleetStateStats.State.active(),
                        Collections.singleton("i-1"),
                        Collections.emptyMap()));

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "fleetId",
                "",
                null,
                Mockito.mock(ComputerConnector.class),
                false,
                false,
                0,
                0,
                2,
                0,
                1,
                false,
                false,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                noScaling);

        final EC2FleetNodeComputer racingComputer = mock(EC2FleetNodeComputer.class);
        when(racingComputer.isIdle()).thenReturn(true);
        when(racingComputer.isAcceptingTasks()).thenReturn(false);
        // Idle at first-pass filter, then a task lands before the under-lock re-verify.
        when(racingComputer.countBusy()).thenReturn(0).thenReturn(1);
        when(jenkins.getComputer("i-1")).thenReturn(racingComputer);

        fleetCloud.scheduleToTerminate("i-1", false, EC2AgentTerminationReason.IDLE_FOR_TOO_LONG);

        // when
        fleetCloud.update();

        // then - dropped by the under-lock re-verify
        verify(ec2Api, never()).terminateInstances(any(Ec2Client.class), any(Set.class));
        assertEquals(
                Collections.singleton("i-1"),
                fleetCloud.getInstanceIdsToTerminate().keySet());
        // target capacity must be computed from the post-drop size; with nothing terminated and numDesired==1,
        // modify() should not be called (or if called, not below numDesired).
        verify(ec2Fleet, never())
                .modify(anyString(), anyString(), anyString(), eq("fleetId"), eq(0), anyInt(), anyInt());
    }

    @Test
    void update_shouldUpdateStateWithMinSpare() throws IOException {
        // given
        final int minSpareSize = 2;
        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);

        final HashMap<String, Instance> instanceIdMap = new HashMap<>();

        when(ec2Api.describeInstances(any(Ec2Client.class), any(Set.class))).thenReturn(instanceIdMap);
        when(jenkins.getComputers()).thenReturn(new Computer[0]);

        final FleetStateStats initState = new FleetStateStats(
                "fleetId", 0, FleetStateStats.State.active(), Collections.emptySet(), Collections.emptyMap());
        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(initState);

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "fleetId",
                "",
                null,
                Mockito.mock(ComputerConnector.class),
                false,
                false,
                0,
                0,
                10,
                minSpareSize,
                1,
                false,
                true,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                noScaling);
        fleetCloud.setStats(initState);

        doNothing().when(jenkins).addNode(any(Node.class));

        // when
        fleetCloud.update();

        // then
        assertEquals(minSpareSize, fleetCloud.getStats().getNumDesired());
    }

    @Test
    void update_shouldAddNodeWithScaledNumExecutors_whenWeightPresentAndEnabled() throws IOException {
        // given
        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);

        final String instanceType = "t3a.medium";
        final String instanceId = "i-0";
        final Instance instance = Instance.builder()
                .publicIpAddress("p-ip")
                .instanceType(instanceType)
                .instanceId(instanceId)
                .build();

        final HashMap<String, Instance> instanceIdMap = new HashMap<>();
        instanceIdMap.put(instanceId, instance);

        when(ec2Api.describeInstances(any(Ec2Client.class), any(Set.class))).thenReturn(instanceIdMap);

        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new FleetStateStats(
                        "fleetId",
                        0,
                        FleetStateStats.State.active(),
                        Collections.singleton(instanceId),
                        Collections.singletonMap(instanceType, 2.0)));

        mockNodeCreatingPart();

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "fleetId",
                "",
                null,
                Mockito.mock(ComputerConnector.class),
                false,
                false,
                0,
                0,
                1,
                0,
                1,
                false,
                true,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                weightedScaling);

        ArgumentCaptor<Node> nodeCaptor = ArgumentCaptor.forClass(Node.class);
        doNothing().when(jenkins).addNode(nodeCaptor.capture());

        // when
        fleetCloud.update();

        // then
        Node actualFleetNode = nodeCaptor.getValue();
        assertEquals(2, actualFleetNode.getNumExecutors());
    }

    @Test
    void update_shouldAddNodeWithNumExecutors_whenWeightPresentAndEnabledButForDiffType() throws IOException {
        // given
        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);

        final String instanceType = "t";
        final String instanceId = "i-0";
        final Instance instance = Instance.builder()
                .publicIpAddress("p-ip")
                .instanceType(instanceType)
                .instanceId(instanceId)
                .build();

        final HashMap<String, Instance> instanceIdMap = new HashMap<>();
        instanceIdMap.put(instanceId, instance);

        when(ec2Api.describeInstances(any(Ec2Client.class), any(Set.class))).thenReturn(instanceIdMap);

        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new FleetStateStats(
                        "fleetId",
                        0,
                        FleetStateStats.State.active(),
                        Collections.singleton(instanceId),
                        Collections.singletonMap("diff-t", 2.0)));

        mockNodeCreatingPart();

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "fleetId",
                "",
                null,
                Mockito.mock(ComputerConnector.class),
                false,
                false,
                0,
                0,
                1,
                0,
                1,
                false,
                true,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                weightedScaling);

        ArgumentCaptor<Node> nodeCaptor = ArgumentCaptor.forClass(Node.class);
        doNothing().when(jenkins).addNode(nodeCaptor.capture());

        // when
        fleetCloud.update();

        // then
        Node actualFleetNode = nodeCaptor.getValue();
        assertEquals(1, actualFleetNode.getNumExecutors());
    }

    @Test
    void update_shouldAddNodeWithRoundToLowScaledNumExecutors_whenWeightPresentAndEnabled() throws IOException {
        // given
        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);

        final String instanceType = "t";
        final String instanceId = "i-0";
        final Instance instance = Instance.builder()
                .publicIpAddress("p-ip")
                .instanceType(instanceType)
                .instanceId(instanceId)
                .build();

        final HashMap<String, Instance> instanceIdMap = new HashMap<>();
        instanceIdMap.put(instanceId, instance);

        when(ec2Api.describeInstances(any(Ec2Client.class), any(Set.class))).thenReturn(instanceIdMap);

        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new FleetStateStats(
                        "fleetId",
                        0,
                        FleetStateStats.State.active(),
                        Collections.singleton(instanceId),
                        Collections.singletonMap(instanceType, 1.44)));

        mockNodeCreatingPart();

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "fleetId",
                "",
                null,
                Mockito.mock(ComputerConnector.class),
                false,
                false,
                0,
                0,
                1,
                0,
                1,
                false,
                true,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                weightedScaling);

        ArgumentCaptor<Node> nodeCaptor = ArgumentCaptor.forClass(Node.class);
        doNothing().when(jenkins).addNode(nodeCaptor.capture());

        // when
        fleetCloud.update();

        // then
        Node actualFleetNode = nodeCaptor.getValue();
        assertEquals(1, actualFleetNode.getNumExecutors());
    }

    @Test
    void update_shouldAddNodeWithRoundToLowScaledNumExecutors_whenWeightPresentAndEnabled1() throws IOException {
        // given
        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);

        final String instanceType = "t3a.medium";
        final String instanceId = "i-0";
        final Instance instance = Instance.builder()
                .publicIpAddress("p-ip")
                .instanceType(instanceType)
                .instanceId(instanceId)
                .build();

        final HashMap<String, Instance> instanceIdMap = new HashMap<>();
        instanceIdMap.put(instanceId, instance);

        when(ec2Api.describeInstances(any(Ec2Client.class), any(Set.class))).thenReturn(instanceIdMap);

        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new FleetStateStats(
                        "fleetId",
                        0,
                        FleetStateStats.State.active(),
                        Collections.singleton(instanceId),
                        Collections.singletonMap(instanceType, 1.5)));

        mockNodeCreatingPart();

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "fleetId",
                "",
                null,
                Mockito.mock(ComputerConnector.class),
                false,
                false,
                0,
                0,
                1,
                0,
                1,
                false,
                true,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                weightedScaling);

        ArgumentCaptor<EC2FleetNode> nodeCaptor = ArgumentCaptor.forClass(EC2FleetNode.class);
        doNothing().when(jenkins).addNode(nodeCaptor.capture());

        // when
        fleetCloud.update();

        // then
        Node actualFleetNode = nodeCaptor.getValue();
        assertEquals(2, actualFleetNode.getNumExecutors());
    }

    @Test
    void update_shouldAddNodeWithScaledToOneNumExecutors_whenWeightPresentButLessOneAndEnabled() {
        // given
        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);

        final String instanceType = "t";
        final String instanceId = "i-0";
        final Instance instance = Instance.builder()
                .publicIpAddress("p-ip")
                .instanceType(instanceType)
                .instanceId(instanceId)
                .build();

        final HashMap<String, Instance> instanceIdMap = new HashMap<>();
        instanceIdMap.put(instanceId, instance);

        when(ec2Api.describeInstances(any(Ec2Client.class), any(Set.class))).thenReturn(instanceIdMap);

        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new FleetStateStats(
                        "fleetId",
                        0,
                        FleetStateStats.State.active(),
                        Collections.singleton(instanceId),
                        Collections.emptyMap()));

        Mockito.doThrow(new UnsupportedOperationException("Test exception"))
                .when(ec2Fleet)
                .modify(anyString(), anyString(), anyString(), anyString(), anyInt(), anyInt(), anyInt());

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "fleetId",
                "",
                null,
                Mockito.mock(ComputerConnector.class),
                false,
                false,
                0,
                0,
                1,
                0,
                1,
                false,
                true,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                weightedScaling);
        // set init state so we can do provision
        fleetCloud.setStats(new FleetStateStats(
                "", 0, FleetStateStats.State.active(), Collections.emptySet(), Collections.emptyMap()));
        // run provision
        fleetCloud.provision(new Cloud.CloudState(null, 0), 1);

        // when
        assertThrows(UnsupportedOperationException.class, fleetCloud::update);
        assertEquals(1, fleetCloud.getToAdd());
    }

    @Test
    void update_givenFailedModifyShouldNotUpdateToAddToDelete() throws IOException {
        // given
        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);

        final String instanceType = "t";
        final String instanceId = "i-0";
        final Instance instance = Instance.builder()
                .publicIpAddress("p-ip")
                .instanceType(instanceType)
                .instanceId(instanceId)
                .build();

        final HashMap<String, Instance> instanceIdMap = new HashMap<>();
        instanceIdMap.put(instanceId, instance);

        when(ec2Api.describeInstances(any(Ec2Client.class), any(Set.class))).thenReturn(instanceIdMap);

        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new FleetStateStats(
                        "fleetId",
                        0,
                        FleetStateStats.State.active(),
                        Collections.singleton(instanceId),
                        Collections.singletonMap(instanceType, .1)));

        mockNodeCreatingPart();

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "fleetId",
                "",
                null,
                Mockito.mock(ComputerConnector.class),
                false,
                false,
                0,
                0,
                1,
                0,
                1,
                false,
                true,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                weightedScaling);

        ArgumentCaptor<Node> nodeCaptor = ArgumentCaptor.forClass(Node.class);
        doNothing().when(jenkins).addNode(nodeCaptor.capture());

        // when
        fleetCloud.update();

        // then
        Node actualFleetNode = nodeCaptor.getValue();
        assertEquals(1, actualFleetNode.getNumExecutors());
    }

    @Test
    void update_givenFleetInModifyingShouldNotDoAnyUpdates() throws IOException {
        // given
        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);

        final String instanceType = "t";
        final String instanceId = "i-0";
        final Instance instance = Instance.builder()
                .publicIpAddress("p-ip")
                .instanceType(instanceType)
                .instanceId(instanceId)
                .build();

        final HashMap<String, Instance> instanceIdMap = new HashMap<>();
        instanceIdMap.put(instanceId, instance);

        when(ec2Api.describeInstances(any(Ec2Client.class), any(Set.class))).thenReturn(instanceIdMap);

        final FleetStateStats stats = new FleetStateStats(
                "fleetId",
                0,
                FleetStateStats.State.modifying(""),
                Collections.singleton(instanceId),
                Collections.singletonMap(instanceType, .1));
        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(stats);

        final FleetStateStats initialState = new FleetStateStats(
                "fleetId",
                0,
                FleetStateStats.State.active(),
                Collections.singleton(instanceId),
                Collections.singletonMap(instanceType, .1));

        mockNodeCreatingPart();

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "fleetId",
                "",
                null,
                Mockito.mock(ComputerConnector.class),
                false,
                false,
                0,
                0,
                1,
                0,
                1,
                false,
                true,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                weightedScaling);
        fleetCloud.setStats(initialState);

        doNothing().when(jenkins).addNode(any(Node.class));

        // when
        FleetStateStats newStats = fleetCloud.update();

        // then
        assertSame(initialState, newStats);
        assertSame(initialState, fleetCloud.getStats());
        verify(ec2Fleet, never())
                .modify(
                        any(String.class),
                        any(String.class),
                        any(String.class),
                        any(String.class),
                        anyInt(),
                        anyInt(),
                        anyInt());
        verify(jenkins, never()).addNode(any(Node.class));
    }

    @Test
    void update_scheduledFuturesExecutesAfterTimeout() throws InterruptedException {
        // given
        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);

        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new FleetStateStats(
                        "", 0, FleetStateStats.State.active(), Collections.emptySet(), Collections.emptyMap()));

        final int timeout = 1;

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "",
                "",
                null,
                null,
                false,
                false,
                0,
                0,
                10,
                0,
                1,
                true,
                false,
                "-1",
                false,
                timeout,
                0,
                1,
                false,
                false,
                noScaling);

        fleetCloud.setStats(new FleetStateStats(
                "", 5, FleetStateStats.State.active(), Collections.emptySet(), Collections.emptyMap()));

        // when
        Collection<NodeProvisioner.PlannedNode> r = fleetCloud.provision(new Cloud.CloudState(null, 0), 1);
        ScheduledFuture<?> scheduledFuture =
                fleetCloud.getPlannedNodeScheduledFutures().get(0);

        // sleep for a little more than the timeout to let the scheduled future execute
        Thread.sleep(TimeUnit.SECONDS.toMillis(fleetCloud.getScheduledFutureTimeoutSec()) + 200);

        // then
        assertTrue(scheduledFuture.isDone());
    }

    @Test
    void update_scheduledFuturesIsCancelledAfterUpdate() {
        // given
        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);

        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new FleetStateStats(
                        "", 0, FleetStateStats.State.active(), Collections.emptySet(), Collections.emptyMap()));

        final int timeout = 1;

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "",
                "",
                null,
                null,
                false,
                false,
                0,
                0,
                10,
                0,
                1,
                true,
                false,
                "-1",
                false,
                timeout,
                0,
                10,
                false,
                false,
                noScaling);

        fleetCloud.setStats(new FleetStateStats(
                "", 5, FleetStateStats.State.active(), Collections.emptySet(), Collections.emptyMap()));

        // when
        Collection<NodeProvisioner.PlannedNode> r = fleetCloud.provision(new Cloud.CloudState(null, 0), 1);
        ScheduledFuture<?> scheduledFuture =
                fleetCloud.getPlannedNodeScheduledFutures().get(0);

        // call update before the timeout expires
        fleetCloud.update();

        // then
        assertTrue(scheduledFuture.isCancelled());
    }

    @Test
    void update_shouldScaleUpToMinSize() {
        // given
        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new FleetStateStats(
                        "", 0, FleetStateStats.State.active(), Collections.emptySet(), Collections.emptyMap()));

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "fleetId",
                "",
                null,
                Mockito.mock(ComputerConnector.class),
                false,
                false,
                0,
                1,
                1,
                0,
                1,
                false,
                true,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                weightedScaling);

        // when
        fleetCloud.update();

        // then
        assertEquals(1, fleetCloud.getStats().getNumDesired());
    }

    @Test
    void update_whenScalingByNodeHardwareWithLessVCPUs_shouldScaleExecutorsByVCPUs() throws IOException {
        when(amazonEC2.describeInstanceTypes(any(DescribeInstanceTypesRequest.class)))
                .thenReturn(DescribeInstanceTypesResponse.builder()
                        .instanceTypes(InstanceTypeInfo.builder()
                                .memoryInfo(MemoryInfo.builder()
                                        .sizeInMiB((long) 4 * MiB_TO_GiB_MULTIPLIER)
                                        .build())
                                .vCpuInfo(VCpuInfo.builder().defaultVCpus(2).build())
                                .build())
                        .build());

        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);

        final Instance instance = Instance.builder()
                .publicIpAddress("p-ip")
                .instanceId("i-0")
                .instanceType(InstanceType.T3_A_MEDIUM)
                .state(InstanceState.builder().name(InstanceStateName.RUNNING).build())
                .build();

        final HashMap<String, Instance> instanceIdMap = new HashMap<>();
        instanceIdMap.put("i-0", instance);

        when(ec2Api.describeInstances(any(Ec2Client.class), any(Set.class))).thenReturn(instanceIdMap);

        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new FleetStateStats(
                        "fleetId",
                        0,
                        FleetStateStats.State.active(),
                        Collections.singleton("i-0"),
                        Collections.emptyMap()));

        mockNodeCreatingPart();

        EC2FleetCloud.NodeHardwareScaler nodeHardwareScaler = new EC2FleetCloud.NodeHardwareScaler(1, 1);

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "fleetId",
                "",
                null,
                Mockito.mock(ComputerConnector.class),
                false,
                false,
                0,
                0,
                10,
                0,
                1,
                true,
                false,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                nodeHardwareScaler);

        ArgumentCaptor<Node> nodeCaptor = ArgumentCaptor.forClass(Node.class);
        doNothing().when(jenkins).addNode(nodeCaptor.capture());

        // when
        fleetCloud.update();

        // then
        Node actualFleetNode = nodeCaptor.getValue();
        assertEquals(2, actualFleetNode.getNumExecutors());
    }

    @Test
    void update_whenDescribeInstanceTypesFails_shouldFallbackToNumExecutorsAndStillAddNode() throws IOException {
        when(amazonEC2.describeInstanceTypes(any(DescribeInstanceTypesRequest.class)))
                .thenThrow(SdkException.create("throttled", null));

        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);

        final Instance instance = Instance.builder()
                .publicIpAddress("p-ip")
                .instanceId("i-0")
                .instanceType(InstanceType.T3_A_MEDIUM)
                .state(InstanceState.builder().name(InstanceStateName.RUNNING).build())
                .build();

        final HashMap<String, Instance> instanceIdMap = new HashMap<>();
        instanceIdMap.put("i-0", instance);

        when(ec2Api.describeInstances(any(Ec2Client.class), any(Set.class))).thenReturn(instanceIdMap);

        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new FleetStateStats(
                        "fleetId",
                        0,
                        FleetStateStats.State.active(),
                        Collections.singleton("i-0"),
                        Collections.emptyMap()));

        mockNodeCreatingPart();

        // configured with 3 executors, node hardware scaling on but describeInstanceTypes will fail
        EC2FleetCloud.NodeHardwareScaler nodeHardwareScaler = new EC2FleetCloud.NodeHardwareScaler(1, 1);

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "fleetId",
                "",
                null,
                Mockito.mock(ComputerConnector.class),
                false,
                false,
                0,
                0,
                10,
                0,
                3,
                true,
                false,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                nodeHardwareScaler);

        ArgumentCaptor<Node> nodeCaptor = ArgumentCaptor.forClass(Node.class);
        doNothing().when(jenkins).addNode(nodeCaptor.capture());

        // when
        fleetCloud.update();

        // then - node is still registered, falling back to the configured numExecutors
        Node actualFleetNode = nodeCaptor.getValue();
        assertEquals(3, actualFleetNode.getNumExecutors());
    }

    @Test
    void update_whenScalingByNodeHardwareWithLessMemory_shouldScaleExecutorsByMemory() throws IOException {
        when(amazonEC2.describeInstanceTypes(any(DescribeInstanceTypesRequest.class)))
                .thenReturn(DescribeInstanceTypesResponse.builder()
                        .instanceTypes(InstanceTypeInfo.builder()
                                .memoryInfo(MemoryInfo.builder()
                                        .sizeInMiB((long) 6 * MiB_TO_GiB_MULTIPLIER)
                                        .build())
                                .vCpuInfo(VCpuInfo.builder().defaultVCpus(8).build())
                                .build())
                        .build());

        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);

        final Instance instance = Instance.builder()
                .publicIpAddress("p-ip")
                .instanceId("i-0")
                .instanceType(InstanceType.T3_A_MEDIUM)
                .state(InstanceState.builder().name(InstanceStateName.RUNNING).build())
                .build();

        final HashMap<String, Instance> instanceIdMap = new HashMap<>();
        instanceIdMap.put("i-0", instance);

        when(ec2Api.describeInstances(any(Ec2Client.class), any(Set.class))).thenReturn(instanceIdMap);

        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new FleetStateStats(
                        "fleetId",
                        0,
                        FleetStateStats.State.active(),
                        Collections.singleton("i-0"),
                        Collections.emptyMap()));

        mockNodeCreatingPart();

        EC2FleetCloud.NodeHardwareScaler nodeHardwareScaler = new EC2FleetCloud.NodeHardwareScaler(2, 2);

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "fleetId",
                "",
                null,
                Mockito.mock(ComputerConnector.class),
                false,
                false,
                0,
                0,
                10,
                0,
                1,
                true,
                false,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                nodeHardwareScaler);

        ArgumentCaptor<Node> nodeCaptor = ArgumentCaptor.forClass(Node.class);
        doNothing().when(jenkins).addNode(nodeCaptor.capture());

        // when
        fleetCloud.update();

        // then
        Node actualFleetNode = nodeCaptor.getValue();
        assertEquals(3, actualFleetNode.getNumExecutors());
    }

    @Test
    void update_whenScalingByNodeHardwareWithNoVCPUs_shouldScaleExecutorsByMemory() throws IOException {
        when(amazonEC2.describeInstanceTypes(any(DescribeInstanceTypesRequest.class)))
                .thenReturn(DescribeInstanceTypesResponse.builder()
                        .instanceTypes(InstanceTypeInfo.builder()
                                .memoryInfo(MemoryInfo.builder()
                                        .sizeInMiB((long) 4 * MiB_TO_GiB_MULTIPLIER)
                                        .build())
                                .vCpuInfo(VCpuInfo.builder().defaultVCpus(2).build())
                                .build())
                        .build());

        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);

        final Instance instance = Instance.builder()
                .publicIpAddress("p-ip")
                .instanceId("i-0")
                .instanceType(InstanceType.T3_A_MEDIUM)
                .state(InstanceState.builder().name(InstanceStateName.RUNNING).build())
                .build();

        final HashMap<String, Instance> instanceIdMap = new HashMap<>();
        instanceIdMap.put("i-0", instance);

        when(ec2Api.describeInstances(any(Ec2Client.class), any(Set.class))).thenReturn(instanceIdMap);

        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new FleetStateStats(
                        "fleetId",
                        0,
                        FleetStateStats.State.active(),
                        Collections.singleton("i-0"),
                        Collections.emptyMap()));

        mockNodeCreatingPart();

        EC2FleetCloud.NodeHardwareScaler nodeHardwareScaler = new EC2FleetCloud.NodeHardwareScaler(0, 1);

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "fleetId",
                "",
                null,
                Mockito.mock(ComputerConnector.class),
                false,
                false,
                0,
                0,
                10,
                0,
                1,
                true,
                false,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                nodeHardwareScaler);

        ArgumentCaptor<Node> nodeCaptor = ArgumentCaptor.forClass(Node.class);
        doNothing().when(jenkins).addNode(nodeCaptor.capture());

        // when
        fleetCloud.update();

        // then
        Node actualFleetNode = nodeCaptor.getValue();
        assertEquals(4, actualFleetNode.getNumExecutors());
    }

    @Test
    void update_whenScalingByNodeHardwareWithNoMemory_shouldScaleExecutorsByVCPUs() throws IOException {
        when(amazonEC2.describeInstanceTypes(any(DescribeInstanceTypesRequest.class)))
                .thenReturn(DescribeInstanceTypesResponse.builder()
                        .instanceTypes(InstanceTypeInfo.builder()
                                .memoryInfo(MemoryInfo.builder()
                                        .sizeInMiB((long) 3 * MiB_TO_GiB_MULTIPLIER)
                                        .build())
                                .vCpuInfo(VCpuInfo.builder().defaultVCpus(8).build())
                                .build())
                        .build());

        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);

        final Instance instance = Instance.builder()
                .publicIpAddress("p-ip")
                .instanceId("i-0")
                .instanceType(InstanceType.T3_A_MEDIUM)
                .state(InstanceState.builder().name(InstanceStateName.RUNNING).build())
                .build();

        final HashMap<String, Instance> instanceIdMap = new HashMap<>();
        instanceIdMap.put("i-0", instance);

        when(ec2Api.describeInstances(any(Ec2Client.class), any(Set.class))).thenReturn(instanceIdMap);

        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new FleetStateStats(
                        "fleetId",
                        0,
                        FleetStateStats.State.active(),
                        Collections.singleton("i-0"),
                        Collections.emptyMap()));

        mockNodeCreatingPart();

        EC2FleetCloud.NodeHardwareScaler nodeHardwareScaler = new EC2FleetCloud.NodeHardwareScaler(2, 0);

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "fleetId",
                "",
                null,
                Mockito.mock(ComputerConnector.class),
                false,
                false,
                0,
                0,
                10,
                0,
                1,
                true,
                false,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                nodeHardwareScaler);

        ArgumentCaptor<Node> nodeCaptor = ArgumentCaptor.forClass(Node.class);
        doNothing().when(jenkins).addNode(nodeCaptor.capture());

        // when
        fleetCloud.update();

        // then
        Node actualFleetNode = nodeCaptor.getValue();
        assertEquals(4, actualFleetNode.getNumExecutors());
    }

    @Test
    void update_whenScalingByNodeHardwareByMemoryWithLowMemory_shouldSetOneExecutor() throws IOException {
        when(amazonEC2.describeInstanceTypes(any(DescribeInstanceTypesRequest.class)))
                .thenReturn(DescribeInstanceTypesResponse.builder()
                        .instanceTypes(InstanceTypeInfo.builder()
                                .memoryInfo(MemoryInfo.builder()
                                        .sizeInMiB((long) 2 * MiB_TO_GiB_MULTIPLIER)
                                        .build())
                                .vCpuInfo(VCpuInfo.builder().defaultVCpus(2).build())
                                .build())
                        .build());

        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);

        final Instance instance = Instance.builder()
                .publicIpAddress("p-ip")
                .instanceId("i-0")
                .instanceType(InstanceType.T3_A_MEDIUM)
                .state(InstanceState.builder().name(InstanceStateName.RUNNING).build())
                .build();

        final HashMap<String, Instance> instanceIdMap = new HashMap<>();
        instanceIdMap.put("i-0", instance);

        when(ec2Api.describeInstances(any(Ec2Client.class), any(Set.class))).thenReturn(instanceIdMap);

        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new FleetStateStats(
                        "fleetId",
                        0,
                        FleetStateStats.State.active(),
                        Collections.singleton("i-0"),
                        Collections.emptyMap()));

        mockNodeCreatingPart();

        EC2FleetCloud.NodeHardwareScaler nodeHardwareScaler = new EC2FleetCloud.NodeHardwareScaler(0, 4);

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "fleetId",
                "",
                null,
                Mockito.mock(ComputerConnector.class),
                false,
                false,
                0,
                0,
                10,
                0,
                1,
                true,
                false,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                nodeHardwareScaler);

        ArgumentCaptor<Node> nodeCaptor = ArgumentCaptor.forClass(Node.class);
        doNothing().when(jenkins).addNode(nodeCaptor.capture());

        // when
        fleetCloud.update();

        // then
        Node actualFleetNode = nodeCaptor.getValue();
        assertEquals(1, actualFleetNode.getNumExecutors());
    }

    @Test
    void update_whenScalingByNodeHardwareByVCPUsWithLowVCPUCount_shouldSetOneExecutor() throws IOException {
        when(amazonEC2.describeInstanceTypes(any(DescribeInstanceTypesRequest.class)))
                .thenReturn(DescribeInstanceTypesResponse.builder()
                        .instanceTypes(InstanceTypeInfo.builder()
                                .memoryInfo(MemoryInfo.builder()
                                        .sizeInMiB((long) 4 * MiB_TO_GiB_MULTIPLIER)
                                        .build())
                                .vCpuInfo(VCpuInfo.builder().defaultVCpus(2).build())
                                .build())
                        .build());

        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);

        final Instance instance = Instance.builder()
                .publicIpAddress("p-ip")
                .instanceId("i-0")
                .instanceType(InstanceType.T3_A_MEDIUM)
                .state(InstanceState.builder().name(InstanceStateName.RUNNING).build())
                .build();

        final HashMap<String, Instance> instanceIdMap = new HashMap<>();
        instanceIdMap.put("i-0", instance);

        when(ec2Api.describeInstances(any(Ec2Client.class), any(Set.class))).thenReturn(instanceIdMap);

        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new FleetStateStats(
                        "fleetId",
                        0,
                        FleetStateStats.State.active(),
                        Collections.singleton("i-0"),
                        Collections.emptyMap()));

        mockNodeCreatingPart();

        EC2FleetCloud.NodeHardwareScaler nodeHardwareScaler = new EC2FleetCloud.NodeHardwareScaler(5, 0);

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "fleetId",
                "",
                null,
                Mockito.mock(ComputerConnector.class),
                false,
                false,
                0,
                0,
                10,
                0,
                1,
                true,
                false,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                nodeHardwareScaler);

        ArgumentCaptor<Node> nodeCaptor = ArgumentCaptor.forClass(Node.class);
        doNothing().when(jenkins).addNode(nodeCaptor.capture());

        // when
        fleetCloud.update();

        // then
        Node actualFleetNode = nodeCaptor.getValue();
        assertEquals(1, actualFleetNode.getNumExecutors());
    }

    @Test
    void update_whenScalingByNodeHardwareWithNoVCPUsAndNoMemory_shouldSetExecutorsToNumExecutors() throws IOException {
        when(amazonEC2.describeInstanceTypes(any(DescribeInstanceTypesRequest.class)))
                .thenReturn(DescribeInstanceTypesResponse.builder()
                        .instanceTypes(InstanceTypeInfo.builder()
                                .memoryInfo(MemoryInfo.builder()
                                        .sizeInMiB((long) 4 * MiB_TO_GiB_MULTIPLIER)
                                        .build())
                                .vCpuInfo(VCpuInfo.builder().defaultVCpus(2).build())
                                .build())
                        .build());

        when(ec2Api.connect(any(String.class), any(String.class), anyString())).thenReturn(amazonEC2);

        final Instance instance = Instance.builder()
                .publicIpAddress("p-ip")
                .instanceId("i-0")
                .state(InstanceState.builder().name(InstanceStateName.RUNNING).build())
                .build();

        final HashMap<String, Instance> instanceIdMap = new HashMap<>();
        instanceIdMap.put("i-0", instance);

        when(ec2Api.describeInstances(any(Ec2Client.class), any(Set.class))).thenReturn(instanceIdMap);

        Mockito.when(ec2Fleet.getState(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new FleetStateStats(
                        "fleetId",
                        0,
                        FleetStateStats.State.active(),
                        Collections.singleton("i-0"),
                        Collections.emptyMap()));

        mockNodeCreatingPart();

        EC2FleetCloud.NodeHardwareScaler nodeHardwareScaler = new EC2FleetCloud.NodeHardwareScaler(0, 0);

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "fleetId",
                "",
                null,
                Mockito.mock(ComputerConnector.class),
                false,
                false,
                0,
                0,
                10,
                0,
                3,
                true,
                false,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                nodeHardwareScaler);

        ArgumentCaptor<Node> nodeCaptor = ArgumentCaptor.forClass(Node.class);
        doNothing().when(jenkins).addNode(nodeCaptor.capture());

        // when
        fleetCloud.update();

        // then
        Node actualFleetNode = nodeCaptor.getValue();
        assertEquals(fleetCloud.getNumExecutors(), actualFleetNode.getNumExecutors());
    }

    @Test
    void update_shouldScaleDownAutoScalingGroupWithWarmPool() throws IllegalAccessException, NoSuchFieldException {
        // Arrange - ASG has a warm pool with instance reuse, so the cloud hands the instances (and
        // their termination reasons) to the fleet's warm-pool scale-down path.
        final AutoScalingGroupFleet autoScalingGroupFleet = mock(AutoScalingGroupFleet.class);
        when(EC2Fleets.get(anyString())).thenReturn(autoScalingGroupFleet);
        when(autoScalingGroupFleet.isAutoScalingGroup()).thenReturn(true);
        when(autoScalingGroupFleet.hasWarmPoolWithInstanceReuse(anyString(), any(), any(), anyString())).thenReturn(true);

        final FleetStateStats stats = new FleetStateStats(
                "fleetId", 1, FleetStateStats.State.active(), Collections.singleton("i-0"), Collections.emptyMap());
        when(autoScalingGroupFleet.getState(anyString(), any(), any(), anyString())).thenReturn(stats);

        EC2FleetCloud fleetCloud = new EC2FleetCloud("TestCloud", "credId", null, "region",
                null, "fleetId", null, null, mock(ComputerConnector.class), false, false,
                0, 0, 10, 0, 1, false, false, null, false, null, null, null, false, false, null);

        HashMap<String, EC2AgentTerminationReason> toTerminate = new HashMap<>();
        toTerminate.put("i-0", EC2AgentTerminationReason.IDLE_FOR_TOO_LONG);
        fleetCloud.setStats(stats);
        Field field = EC2FleetCloud.class.getDeclaredField("instanceIdsToTerminate");
        field.setAccessible(true);
        field.set(fleetCloud, toTerminate);

        // Act
        fleetCloud.update();

        // Assert - the whole map is delegated to the fleet's warm-pool scale-down, not direct termination
        verify(autoScalingGroupFleet).scaleDownWithWarmPool(anyString(), any(), any(), eq("fleetId"),
                argThat(m -> m != null && m.containsKey("i-0")));
        verify(autoScalingGroupFleet, never()).terminateInstances(anyString(), any(), any(), any());
    }

    @Test
    void update_shouldTerminateAutoScalingGroupDirectlyWithoutWarmPool() throws IllegalAccessException, NoSuchFieldException {
        // Arrange - no warm pool with instance reuse, so the cloud terminates the instances directly.
        final AutoScalingGroupFleet autoScalingGroupFleet = mock(AutoScalingGroupFleet.class);
        when(EC2Fleets.get(anyString())).thenReturn(autoScalingGroupFleet);
        when(autoScalingGroupFleet.isAutoScalingGroup()).thenReturn(true);
        when(autoScalingGroupFleet.hasWarmPoolWithInstanceReuse(anyString(), any(), any(), anyString())).thenReturn(false);

        final FleetStateStats stats = new FleetStateStats(
                "fleetId", 1, FleetStateStats.State.active(), Collections.singleton("i-0"), Collections.emptyMap());
        when(autoScalingGroupFleet.getState(anyString(), any(), any(), anyString())).thenReturn(stats);

        EC2FleetCloud fleetCloud = new EC2FleetCloud("TestCloud", "credId", null, "region",
                null, "fleetId", null, null, mock(ComputerConnector.class), false, false,
                0, 0, 10, 0, 1, false, false, null, false, null, null, null, false, false, null);

        HashMap<String, EC2AgentTerminationReason> toTerminate = new HashMap<>();
        toTerminate.put("i-0", EC2AgentTerminationReason.IDLE_FOR_TOO_LONG);
        fleetCloud.setStats(stats);
        Field field = EC2FleetCloud.class.getDeclaredField("instanceIdsToTerminate");
        field.setAccessible(true);
        field.set(fleetCloud, toTerminate);

        // Act
        fleetCloud.update();

        // Assert - instances are terminated directly, warm-pool scale-down is not used
        verify(autoScalingGroupFleet).terminateInstances(anyString(), any(), any(), eq(Collections.singleton("i-0")));
        verify(autoScalingGroupFleet, never()).scaleDownWithWarmPool(anyString(), any(), any(), anyString(), any());
    }

    @Test
    void update_shouldTerminateInstancesInEC2Api() throws NoSuchFieldException, IllegalAccessException {
        // Arrange
        final EC2Fleet ec2Fleet = mock(EC2Fleet.class);
        when(EC2Fleets.get(anyString())).thenReturn(ec2Fleet);
        when(ec2Fleet.isAutoScalingGroup()).thenReturn(false);

        final Ec2Client amazonEC2 = mock(Ec2Client.class);
        when(Registry.getEc2Api().connect(anyString(), any(), any())).thenReturn(amazonEC2);

        final FleetStateStats stats = new FleetStateStats(
                "fleetId", 1, FleetStateStats.State.active(), Collections.singleton("i-0"), Collections.emptyMap());
        when(ec2Fleet.getState(anyString(), any(), any(), anyString())).thenReturn(stats);

        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                null,
                "fleetId",
                null,
                null,
                mock(ComputerConnector.class),
                false,
                false,
                0,
                0,
                10,
                0,
                1,
                false,
                false,
                null,
                false,
                null,
                null,
                null,
                false,
                false,
                null);

        // Set up instanceIdsToTerminate
        HashMap<String, EC2AgentTerminationReason> toTerminate = new HashMap<>();
        toTerminate.put("i-0", EC2AgentTerminationReason.MAX_TOTAL_USES_EXHAUSTED);
        fleetCloud.setStats(stats);
        Field field = EC2FleetCloud.class.getDeclaredField("instanceIdsToTerminate");
        field.setAccessible(true);
        field.set(fleetCloud, toTerminate);

        // Under-lock re-verify requires a safely-terminable Computer
        when(jenkins.getComputer("i-0")).thenReturn(idleComputer);

        // Act
        fleetCloud.update();

        // Assert
        verify(Registry.getEc2Api()).terminateInstances(eq(amazonEC2), eq(Collections.singleton("i-0")));
    }

    @Test
    void removeScheduledFutures_success() {
        // given
        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "fleetId",
                "",
                null,
                Mockito.mock(ComputerConnector.class),
                false,
                false,
                0,
                0,
                1,
                0,
                1,
                false,
                true,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                weightedScaling);

        ArrayList<ScheduledFuture<?>> scheduledFutures = new ArrayList<>();
        scheduledFutures.add(mock(ScheduledFuture.class));
        fleetCloud.setPlannedNodeScheduledFutures(scheduledFutures);

        // when
        boolean result = fleetCloud.removePlannedNodeScheduledFutures(1);

        // then
        assertEquals(0, fleetCloud.getPlannedNodeScheduledFutures().size());
        assertTrue(result);
    }

    @Test
    void removeScheduledFutures_scheduledFutureIsEmpty() {
        // given
        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "fleetId",
                "",
                null,
                Mockito.mock(ComputerConnector.class),
                false,
                false,
                0,
                0,
                1,
                0,
                1,
                false,
                true,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                weightedScaling);

        ArrayList<ScheduledFuture<?>> scheduledFutures = new ArrayList<>();
        fleetCloud.setPlannedNodeScheduledFutures(scheduledFutures);

        // when
        boolean result = fleetCloud.removePlannedNodeScheduledFutures(1);

        // then
        assertFalse(result);
    }

    @Test
    void removeScheduledFutures_numToRemoveIsZero() {
        // given
        EC2FleetCloud fleetCloud = new EC2FleetCloud(
                "TestCloud",
                "credId",
                null,
                "region",
                "",
                "fleetId",
                "",
                null,
                Mockito.mock(ComputerConnector.class),
                false,
                false,
                0,
                0,
                1,
                0,
                1,
                false,
                true,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                weightedScaling);

        ArrayList<ScheduledFuture<?>> scheduledFutures = new ArrayList<>();
        scheduledFutures.add(mock(ScheduledFuture.class));
        fleetCloud.setPlannedNodeScheduledFutures(scheduledFutures);

        // when
        boolean result = fleetCloud.removePlannedNodeScheduledFutures(0);

        // then
        assertEquals(1, fleetCloud.getPlannedNodeScheduledFutures().size());
        assertFalse(result);
    }

    @Test
    void descriptorImpl_doFillRegionItems_returnStaticRegionsIfApiCallFailed() {
        Ec2Client amazonEC2Client = mock(Ec2Client.class);
        when(ec2Api.connect(anyString(), anyString(), anyString())).thenReturn(amazonEC2Client);

        ListBoxModel r = new EC2FleetCloud.DescriptorImpl().doFillRegionItems("");
        HashSet<String> staticRegions = new HashSet<>(RegionInfo.getRegionNames());
        staticRegions.addAll(software.amazon.awssdk.regions.Region.regions().stream()
                .map(software.amazon.awssdk.regions.Region::id)
                .collect(Collectors.toSet()));

        assertThat(staticRegions.size(), greaterThan(0));
        assertEquals(staticRegions.size(), r.size());
    }

    @Test
    void descriptorImpl_doTestConnection_NoMissingPermissions() {
        try (MockedConstruction<AwsPermissionChecker> mockedAwsPermissionChecker = Mockito.mockConstruction(
                AwsPermissionChecker.class,
                (awsPermissionChecker, context) ->
                        when(awsPermissionChecker.getMissingPermissions(null)).thenReturn(new ArrayList<>()))) {
            final FormValidation formValidation =
                    new EC2FleetCloud.DescriptorImpl().doTestConnection("credentials", null, null, null);

            assertTrue(formValidation.getMessage().contains("Success"));
        }
    }

    @Test
    void descriptorImpl_doTestConnection_missingDescribeInstancePermission() {
        try (MockedConstruction<AwsPermissionChecker> mockedAwsPermissionChecker = Mockito.mockConstruction(
                AwsPermissionChecker.class,
                (awsPermissionChecker, context) -> when(awsPermissionChecker.getMissingPermissions(null))
                        .thenReturn(
                                Collections.singletonList(AwsPermissionChecker.FleetAPI.DescribeInstances.name())))) {
            final FormValidation formValidation =
                    new EC2FleetCloud.DescriptorImpl().doTestConnection("credentials", null, null, null);

            assertThat(
                    formValidation.getMessage(),
                    containsString(AwsPermissionChecker.FleetAPI.DescribeInstances.name()));
        }
    }

    @Test
    void descriptorImpl_doTestConnection_missingMultiplePermissions() {
        try (MockedConstruction<AwsPermissionChecker> mockedAwsPermissionChecker =
                Mockito.mockConstruction(AwsPermissionChecker.class, (awsPermissionChecker, context) -> {
                    final List<String> missingPermissions = new ArrayList<>();
                    missingPermissions.add(AwsPermissionChecker.FleetAPI.DescribeInstances.name());
                    missingPermissions.add(AwsPermissionChecker.FleetAPI.CreateTags.name());

                    when(awsPermissionChecker.getMissingPermissions(null)).thenReturn(missingPermissions);
                })) {
            final FormValidation formValidation =
                    new EC2FleetCloud.DescriptorImpl().doTestConnection("credentials", null, null, null);

            assertThat(
                    formValidation.getMessage(),
                    containsString(AwsPermissionChecker.FleetAPI.DescribeInstances.name()));
            assertThat(formValidation.getMessage(), containsString(AwsPermissionChecker.FleetAPI.CreateTags.name()));
        }
    }

    @Test
    void descriptorImpl_doTestConnection_rejectsLookalikeEndpoint() {
        try (MockedConstruction<AwsPermissionChecker> mockedAwsPermissionChecker =
                Mockito.mockConstruction(AwsPermissionChecker.class)) {
            final FormValidation formValidation = new EC2FleetCloud.DescriptorImpl()
                    .doTestConnection("credentials", null, "https://evilamazonaws.com", null);

            assertEquals(Kind.ERROR, formValidation.kind);
            assertThat(formValidation.getMessage(), containsString("valid AWS endpoint URL"));
            assertEquals(0, mockedAwsPermissionChecker.constructed().size());
        }
    }

    @Test
    void descriptorImpl_doFillFleetItems_invalidEndpoint_returnsDefaultOnly() {
        final ListBoxModel r = new EC2FleetCloud.DescriptorImpl()
                .doFillFleetItems(false, null, "https://evilamazonaws.com", null, null);

        assertEquals(1, r.size());
        assertEquals("", r.get(0).value);
    }

    @Test
    void descriptorImpl_doFillFleetItems_invalidRegion_returnsDefaultOnly() {
        final ListBoxModel r =
                new EC2FleetCloud.DescriptorImpl().doFillFleetItems(false, "us-east-1.amazonaws.com", null, null, null);

        assertEquals(1, r.size());
        assertEquals("", r.get(0).value);
    }

    @Test
    void descriptorImpl_doTestConnection_allowsMixedCaseChinaEndpoint() {
        try (MockedConstruction<AwsPermissionChecker> mockedAwsPermissionChecker = Mockito.mockConstruction(
                AwsPermissionChecker.class,
                (awsPermissionChecker, context) ->
                        when(awsPermissionChecker.getMissingPermissions(null)).thenReturn(new ArrayList<>()))) {
            final FormValidation formValidation = new EC2FleetCloud.DescriptorImpl()
                    .doTestConnection("credentials", null, "HTTPS://EC2.CN-NORTH-1.AMAZONAWS.COM.CN", null);

            assertEquals(Kind.OK, formValidation.kind);
            assertThat(formValidation.getMessage(), containsString("Success"));
        }
    }

    @Test
    void descriptorImpl_doTestConnection_rejectsInvalidRegion() {
        try (MockedConstruction<AwsPermissionChecker> mockedAwsPermissionChecker =
                Mockito.mockConstruction(AwsPermissionChecker.class)) {
            final FormValidation formValidation = new EC2FleetCloud.DescriptorImpl()
                    .doTestConnection("credentials", "us-east-1.amazonaws.com", null, null);

            assertEquals(Kind.ERROR, formValidation.kind);
            assertThat(formValidation.getMessage(), containsString("valid AWS region name"));
            assertEquals(0, mockedAwsPermissionChecker.constructed().size());
        }
    }

    @Test
    void descriptorImpl_doFillRegionItems_returnStaticRegionsAndDynamic() {
        Ec2Client amazonEC2Client = mock(Ec2Client.class);
        when(ec2Api.connect(anyString(), nullable(String.class), nullable(String.class)))
                .thenReturn(amazonEC2Client);
        when(amazonEC2Client.describeRegions())
                .thenReturn(DescribeRegionsResponse.builder()
                        .regions(Region.builder().regionName("dynamic-region").build())
                        .build());

        ListBoxModel r = new EC2FleetCloud.DescriptorImpl().doFillRegionItems("");
        HashSet<String> staticRegions = new HashSet<>(RegionInfo.getRegionNames());
        staticRegions.addAll(software.amazon.awssdk.regions.Region.regions().stream()
                .map(software.amazon.awssdk.regions.Region::id)
                .collect(Collectors.toSet()));

        assertThat(r.size(), greaterThan(0));
        assertThat(r.toString(), containsString("dynamic-region"));
        assertEquals(staticRegions.size() + 1, r.size());
    }

    @Test
    void descriptorImpl_doFillRegionItems_shouldDisplayRegionCodeWhenRegionDescriptionMissing() {
        final String dynamicRegion = "dynamic-region";
        Ec2Client amazonEC2Client = mock(Ec2Client.class);
        when(ec2Api.connect(anyString(), nullable(String.class), nullable(String.class)))
                .thenReturn(amazonEC2Client);
        when(amazonEC2Client.describeRegions())
                .thenReturn(DescribeRegionsResponse.builder()
                        .regions(Region.builder().regionName(dynamicRegion).build())
                        .build());

        final ListBoxModel regionsListBoxModel = new EC2FleetCloud.DescriptorImpl().doFillRegionItems("");
        boolean isPresent = false;

        for (final ListBoxModel.Option item : regionsListBoxModel) {
            if (StringUtils.equals(item.value, dynamicRegion)) {
                isPresent = true;
                // verify that display name is same when description is missing
                assertEquals(dynamicRegion, item.name);
            }
        }
        if (!isPresent) {
            fail("Dynamic Region not added to the list");
        }
    }

    @Test
    void descriptorImpl_doFillRegionItems_shouldDisplayVirginiaDescription() {
        final String regionName = "us-east-1";
        final String displayName = "us-east-1 US East (N. Virginia)";
        Ec2Client amazonEC2Client = mock(Ec2Client.class);
        when(ec2Api.connect(anyString(), nullable(String.class), nullable(String.class)))
                .thenReturn(amazonEC2Client);
        when(amazonEC2Client.describeRegions())
                .thenReturn(DescribeRegionsResponse.builder()
                        .regions(Region.builder().regionName(regionName).build())
                        .build());

        final ListBoxModel regionsListBoxModel = new EC2FleetCloud.DescriptorImpl().doFillRegionItems("");
        boolean isPresent = false;

        for (final ListBoxModel.Option item : regionsListBoxModel) {
            if (StringUtils.equals(item.value, regionName)) {
                isPresent = true;
                assertEquals(displayName, item.name);
            }
        }
        if (!isPresent) {
            fail(String.format("%s not added to the region list", regionName));
        }
    }

    @Test
    void descriptorImpl_doFillRegionItems_returnConsistOrderBetweenCalls() {
        Ec2Client amazonEC2Client = mock(Ec2Client.class);
        when(ec2Api.connect(anyString(), nullable(String.class), nullable(String.class)))
                .thenReturn(amazonEC2Client);
        when(amazonEC2Client.describeRegions())
                .thenReturn(DescribeRegionsResponse.builder()
                        .regions(Region.builder().regionName("dynamic-region").build())
                        .build());

        ListBoxModel r1 = new EC2FleetCloud.DescriptorImpl().doFillRegionItems("");
        ListBoxModel r2 = new EC2FleetCloud.DescriptorImpl().doFillRegionItems("");
        ListBoxModel r3 = new EC2FleetCloud.DescriptorImpl().doFillRegionItems("");

        assertEquals(r1.toString(), r2.toString());
        assertEquals(r2.toString(), r3.toString());
    }

    @Test
    void descriptorImpl_doCheckFleetName_validName() {
        FormValidation formValidation = new EC2FleetCloud.DescriptorImpl().doCheckFleet("FleetCloud");
        assertEquals(Kind.OK, formValidation.kind);
    }

    @Test
    void descriptorImpl_doCheckFleetName_invalidName() {
        FormValidation formValidation = new EC2FleetCloud.DescriptorImpl().doCheckFleet(null);
        assertEquals(Kind.ERROR, formValidation.kind);
    }

    @Test
    void descriptorImpl_doFillFleetItems_returnEmptyListIfNoEmptyEC2Fleet() {
        ListBoxModel r = new EC2FleetCloud.DescriptorImpl().doFillFleetItems(false, "", "", "", "");

        assertEquals(1, r.size());
        assertEquals("", r.get(0).value);
    }

    @Test
    void descriptorImpl_doFillFleetItems_returnFleetsProvidedByAllEC2Fleets() {
        final EC2Fleet ec2SpotFleet = mock(EC2SpotFleet.class);
        final EC2Fleet autoScalingGroupFleet = mock(AutoScalingGroupFleet.class);
        mockedEc2Fleets.when(EC2Fleets::all).thenReturn(Arrays.asList(ec2SpotFleet, autoScalingGroupFleet));

        ListBoxModel r = new EC2FleetCloud.DescriptorImpl().doFillFleetItems(false, "", "", "", "");

        assertEquals(1, r.size());
        assertEquals("", r.get(0).value);
        verify(ec2SpotFleet).describe("", "", "", r, "", false);
        verify(autoScalingGroupFleet).describe("", "", "", r, "", false);
    }

    @Test
    void descriptorImpl_doFillFleetItems_returnEmptyListIfAnyException() {
        final EC2Fleet ec2SpotFleet = mock(EC2SpotFleet.class);
        doThrow(new RuntimeException("test"))
                .when(ec2SpotFleet)
                .describe(anyString(), anyString(), anyString(), any(ListBoxModel.class), anyString(), anyBoolean());

        final EC2Fleet autoScalingGroupFleet = mock(AutoScalingGroupFleet.class);
        mockedEc2Fleets.when(EC2Fleets::all).thenReturn(Arrays.asList(ec2SpotFleet, autoScalingGroupFleet));

        ListBoxModel r = new EC2FleetCloud.DescriptorImpl().doFillFleetItems(false, "", "", "", "");

        assertEquals(1, r.size());
        assertEquals("", r.get(0).value);
    }

    @Test
    void descriptorImpl_doCheckFleet_default() {
        FormValidation formValidation = new EC2FleetCloud.DescriptorImpl().doCheckFleet("");
        assertEquals(Kind.ERROR, formValidation.kind);
    }

    @Test
    void descriptorImpl_doCheckFleet_nonDefault() {
        FormValidation formValidation = new EC2FleetCloud.DescriptorImpl().doCheckFleet("ASG1");
        assertEquals(Kind.OK, formValidation.kind);
    }

    @Test
    void getDisplayName_returnDisplayName() {
        EC2FleetCloud ec2FleetCloud = new EC2FleetCloud(
                "CloudName",
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                false,
                false,
                null,
                0,
                1,
                0,
                1,
                true,
                false,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                noScaling);
        assertEquals("CloudName", ec2FleetCloud.getDisplayName());
    }

    @Test
    void getAwsCredentialsId_returnNull_whenNoCredentialsIdOrAwsCredentialsId() {
        EC2FleetCloud ec2FleetCloud = new EC2FleetCloud(
                "TestCloud",
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                false,
                false,
                null,
                0,
                1,
                0,
                1,
                true,
                false,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                noScaling);
        assertNull(ec2FleetCloud.getAwsCredentialsId());
    }

    @Test
    void getAwsCredentialsId_returnValue_whenCredentialsIdPresent() {
        EC2FleetCloud ec2FleetCloud = new EC2FleetCloud(
                "TestCloud",
                null,
                "Opa",
                null,
                null,
                null,
                null,
                null,
                null,
                false,
                false,
                null,
                0,
                1,
                0,
                1,
                true,
                false,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                noScaling);
        assertEquals("Opa", ec2FleetCloud.getAwsCredentialsId());
    }

    @Test
    void getAwsCredentialsId_returnValue_whenAwsCredentialsIdPresent() {
        EC2FleetCloud ec2FleetCloud = new EC2FleetCloud(
                "TestCloud",
                "Opa",
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                false,
                false,
                null,
                0,
                1,
                0,
                1,
                true,
                false,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                noScaling);
        assertEquals("Opa", ec2FleetCloud.getAwsCredentialsId());
    }

    @Test
    void getAwsCredentialsId_returnAwsCredentialsId_whenAwsCredentialsIdAndCredentialsIdPresent() {
        EC2FleetCloud ec2FleetCloud = new EC2FleetCloud(
                "TestCloud",
                "A",
                "B",
                null,
                null,
                null,
                null,
                null,
                null,
                false,
                false,
                null,
                0,
                1,
                0,
                1,
                true,
                false,
                "-1",
                false,
                0,
                0,
                10,
                false,
                false,
                noScaling);
        assertEquals("A", ec2FleetCloud.getAwsCredentialsId());
    }

    // todo create test cases update failed to modify fleet

    @Test
    void getCloudStatusInterval_returnCloudStatusInterval() {
        EC2FleetCloud ec2FleetCloud = new EC2FleetCloud(
                "CloudName",
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                false,
                false,
                null,
                0,
                1,
                0,
                1,
                true,
                false,
                "-1",
                false,
                0,
                0,
                45,
                false,
                false,
                noScaling);
        assertEquals(45, ec2FleetCloud.getCloudStatusIntervalSec());
    }

    @Test
    void create_numExecutorsLessThenOneShouldUpgradedToOne() {
        EC2FleetCloud ec2FleetCloud = new EC2FleetCloud(
                "CloudName",
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                false,
                false,
                null,
                0,
                1,
                0,
                0,
                true,
                false,
                "-1",
                false,
                0,
                0,
                45,
                false,
                false,
                noScaling);
        assertEquals(1, ec2FleetCloud.getNumExecutors());
    }

    @Test
    void hasUnlimitedUsesForNodes_shouldReturnTrueWhenUnlimited() {
        final int maxTotalUses = -1;
        EC2FleetCloud ec2FleetCloud = new EC2FleetCloud(
                "CloudName",
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                false,
                false,
                null,
                0,
                1,
                0,
                0,
                true,
                false,
                String.valueOf(maxTotalUses),
                false,
                0,
                0,
                45,
                false,
                false,
                noScaling);
        assertTrue(ec2FleetCloud.hasUnlimitedUsesForNodes());
    }

    @Test
    void hasUnlimitedUsesForNodes_shouldReturnDefaultTrueForNull() {
        final String maxTotalUses = null;
        EC2FleetCloud ec2FleetCloud = new EC2FleetCloud(
                "CloudName",
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                false,
                false,
                null,
                0,
                1,
                0,
                0,
                true,
                false,
                maxTotalUses,
                false,
                0,
                0,
                45,
                false,
                false,
                noScaling);
        assertTrue(ec2FleetCloud.hasUnlimitedUsesForNodes());
    }

    @Test
    void hasUnlimitedUsesForNodes_shouldReturnDefaultTrueForEmptyString() {
        final String maxTotalUses = "";
        EC2FleetCloud ec2FleetCloud = new EC2FleetCloud(
                "CloudName",
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                false,
                false,
                null,
                0,
                1,
                0,
                0,
                true,
                false,
                maxTotalUses,
                false,
                0,
                0,
                45,
                false,
                false,
                noScaling);
        assertTrue(ec2FleetCloud.hasUnlimitedUsesForNodes());
    }

    @Test
    void hasUnlimitedUsesForNodes_shouldReturnFalseWhenLimited() {
        final int maxTotalUses = 5;
        EC2FleetCloud ec2FleetCloud = new EC2FleetCloud(
                "CloudName",
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                false,
                false,
                null,
                0,
                1,
                0,
                0,
                true,
                false,
                String.valueOf(maxTotalUses),
                false,
                0,
                0,
                45,
                false,
                false,
                noScaling);
        assertFalse(ec2FleetCloud.hasUnlimitedUsesForNodes());
    }

    private void mockNodeCreatingPart() {
        when(jenkins.getNodesObject()).thenReturn(mock(Nodes.class));

        ExtensionList labelFinder = mock(ExtensionList.class);
        when(labelFinder.iterator()).thenReturn(Collections.emptyIterator());
        mockedLabelFinder.when(LabelFinder::all).thenReturn(labelFinder);

        // mocking part of node creation process Jenkins.get().getLabelAtom(l)
        when(jenkins.getLabelAtom(anyString())).thenReturn(new LabelAtom("mock-label"));
    }
}
