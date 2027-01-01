package main

import (
	"bytes"
	"crypto/ed25519"
	"crypto/rand"
	"encoding/pem"
	"errors"
	"fmt"
	"io"
	"net"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"

	"golang.org/x/crypto/ssh"
)

type testServerOpts struct {
	expectedUser     string
	expectedPassword string
	kbdInteractive   bool
	authorizedKey    ssh.PublicKey
	exitStatus       uint32
	sftpHandler      func(ch ssh.Channel, in <-chan *ssh.Request)
}

func startTestSSHServer(t *testing.T, opts testServerOpts) (host, port string, hostSigner ssh.Signer, cleanup func()) {
	t.Helper()

	_, hostPriv, err := ed25519.GenerateKey(rand.Reader)
	if err != nil {
		t.Fatalf("generate host key: %v", err)
	}
	hostSigner, err = ssh.NewSignerFromKey(hostPriv)
	if err != nil {
		t.Fatalf("host signer: %v", err)
	}

	serverCfg := &ssh.ServerConfig{}
	if opts.expectedPassword != "" {
		if opts.kbdInteractive {
			serverCfg.KeyboardInteractiveCallback = func(conn ssh.ConnMetadata, client ssh.KeyboardInteractiveChallenge) (*ssh.Permissions, error) {
				if conn.User() != opts.expectedUser {
					return nil, errors.New("bad user")
				}
				answers, err := client("", "", []string{"Password: "}, []bool{false})
				if err != nil || len(answers) != 1 || answers[0] != opts.expectedPassword {
					return nil, errors.New("bad password")
				}
				return &ssh.Permissions{}, nil
			}
		} else {
			serverCfg.PasswordCallback = func(conn ssh.ConnMetadata, pass []byte) (*ssh.Permissions, error) {
				if conn.User() == opts.expectedUser && string(pass) == opts.expectedPassword {
					return &ssh.Permissions{}, nil
				}
				return nil, errors.New("invalid credentials")
			}
		}
	}
	if opts.authorizedKey != nil {
		serverCfg.PublicKeyCallback = func(conn ssh.ConnMetadata, key ssh.PublicKey) (*ssh.Permissions, error) {
			if conn.User() == opts.expectedUser && bytes.Equal(key.Marshal(), opts.authorizedKey.Marshal()) {
				return &ssh.Permissions{}, nil
			}
			return nil, errors.New("unauthorized key")
		}
	}
	serverCfg.AddHostKey(hostSigner)

	ln, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatalf("listen: %v", err)
	}

	go func() {
		for {
			conn, err := ln.Accept()
			if err != nil {
				return
			}
			go handleTestSSHConn(conn, serverCfg, opts)
		}
	}()

	host, port, err = net.SplitHostPort(ln.Addr().String())
	if err != nil {
		t.Fatalf("split host/port: %v", err)
	}
	return host, port, hostSigner, func() { _ = ln.Close() }
}

func handleTestSSHConn(conn net.Conn, serverCfg *ssh.ServerConfig, opts testServerOpts) {
	defer conn.Close()
	_, chans, reqs, err := ssh.NewServerConn(conn, serverCfg)
	if err != nil {
		return
	}
	go ssh.DiscardRequests(reqs)

	for newChan := range chans {
		if newChan.ChannelType() != "session" {
			_ = newChan.Reject(ssh.UnknownChannelType, "unsupported")
			continue
		}
		ch, requests, err := newChan.Accept()
		if err != nil {
			continue
		}
		go func(ch ssh.Channel, in <-chan *ssh.Request) {
			defer ch.Close()
			for req := range in {
				if req.Type == "subsystem" && len(req.Payload) >= 4 && string(req.Payload[4:]) == "sftp" {
					_ = req.Reply(true, nil)
					if opts.sftpHandler != nil {
						opts.sftpHandler(ch, in)
						return
					}
					// Echo stdin back to stdout with a prefix, then send exit-status.
					data, _ := io.ReadAll(ch)
					_, _ = fmt.Fprintf(ch, "echo:%s", string(data))
					_, _ = ch.SendRequest("exit-status", false, ssh.Marshal(struct{ Status uint32 }{opts.exitStatus}))
					return
				}
				_ = req.Reply(false, nil)
			}
		}(ch, requests)
	}
}

func generateTestClientKey(t *testing.T, passphrase string) (key string, pub ssh.PublicKey) {
	t.Helper()

	pubKey, privKey, err := ed25519.GenerateKey(rand.Reader)
	if err != nil {
		t.Fatalf("generate client key: %v", err)
	}
	pub, err = ssh.NewPublicKey(pubKey)
	if err != nil {
		t.Fatalf("ssh public key: %v", err)
	}

	var block *pem.Block
	if passphrase != "" {
		block, err = ssh.MarshalPrivateKeyWithPassphrase(privKey, "", []byte(passphrase))
	} else {
		block, err = ssh.MarshalPrivateKey(privKey, "")
	}
	if err != nil {
		t.Fatalf("marshal private key: %v", err)
	}

	return string(pem.EncodeToMemory(block)), pub
}

func TestProbeAndPasswordAuth(t *testing.T) {
	host, port, _, cleanup := startTestSSHServer(t, testServerOpts{
		expectedUser:     "backup",
		expectedPassword: "secret-password",
	})
	defer cleanup()

	knownHosts := filepath.Join(t.TempDir(), "known_hosts")

	// 1. Probe host key without credentials
	var out, errBuf bytes.Buffer
	err := run([]string{"-probe", "-host", host, "-port", port, "-known-hosts", knownHosts}, strings.NewReader(""), &out, &errBuf)
	if err != nil {
		t.Fatalf("probe failed: %v", err)
	}
	content, err := os.ReadFile(knownHosts)
	if err != nil {
		t.Fatalf("read known_hosts: %v", err)
	}
	if !strings.Contains(string(content), "ssh-ed25519") {
		t.Fatalf("unexpected known_hosts content: %q", string(content))
	}

	// 2. Connect with password via env var and verify SFTP subsystem stdio piping
	t.Setenv("RESTOID_SSH_PASSWORD", "secret-password")
	out.Reset()
	errBuf.Reset()
	err = run(
		[]string{"-host", host, "-port", port, "-user", "backup", "-known-hosts", knownHosts},
		strings.NewReader("hello-sftp"),
		&out,
		&errBuf,
	)
	if err != nil {
		t.Fatalf("password sftp run failed: %v", err)
	}
	if out.String() != "echo:hello-sftp" {
		t.Fatalf("unexpected stdout: %q", out.String())
	}
}

func TestKeyboardInteractiveAuth(t *testing.T) {
	host, port, _, cleanup := startTestSSHServer(t, testServerOpts{
		expectedUser:     "pamuser",
		expectedPassword: "pam-password",
		kbdInteractive:   true,
	})
	defer cleanup()

	knownHosts := filepath.Join(t.TempDir(), "known_hosts")
	if err := run([]string{"-probe", "-host", host, "-port", port, "-known-hosts", knownHosts}, strings.NewReader(""), io.Discard, io.Discard); err != nil {
		t.Fatalf("probe failed: %v", err)
	}

	t.Setenv("RESTOID_SSH_PASSWORD", "pam-password")
	var out bytes.Buffer
	err := run(
		[]string{"-host", host, "-port", port, "-user", "pamuser", "-known-hosts", knownHosts},
		strings.NewReader("kbd-ok"),
		&out,
		io.Discard,
	)
	if err != nil {
		t.Fatalf("keyboard-interactive run failed: %v", err)
	}
	if out.String() != "echo:kbd-ok" {
		t.Fatalf("unexpected stdout: %q", out.String())
	}
}

func TestKeyAuthWithAndWithoutPassphrase(t *testing.T) {
	for _, passphrase := range []string{"", "top-secret-passphrase"} {
		name := "unencrypted"
		if passphrase != "" {
			name = "encrypted"
		}
		t.Run(name, func(t *testing.T) {
			key, pub := generateTestClientKey(t, passphrase)
			host, port, _, cleanup := startTestSSHServer(t, testServerOpts{
				expectedUser:  "keyuser",
				authorizedKey: pub,
			})
			defer cleanup()

			knownHosts := filepath.Join(t.TempDir(), "known_hosts")
			if err := run([]string{"-probe", "-host", host, "-port", port, "-known-hosts", knownHosts}, strings.NewReader(""), io.Discard, io.Discard); err != nil {
				t.Fatalf("probe failed: %v", err)
			}

			t.Setenv("RESTOID_SSH_IDENTITY", key)
			t.Setenv("RESTOID_SSH_KEY_PASSPHRASE", passphrase)
			var out bytes.Buffer
			err := run(
				[]string{"-host", host, "-port", port, "-user", "keyuser", "-known-hosts", knownHosts},
				strings.NewReader("key-ok"),
				&out,
				io.Discard,
			)
			if err != nil {
				t.Fatalf("key auth run failed: %v", err)
			}
			if out.String() != "echo:key-ok" {
				t.Fatalf("unexpected stdout: %q", out.String())
			}
		})
	}
}

func TestPublicKeyFromPrivateKey(t *testing.T) {
	for _, passphrase := range []string{"", "top-secret-passphrase"} {
		keyPath, pub := generateTestClientKey(t, passphrase)
		keyData, err := os.ReadFile(keyPath)
		if err != nil {
			t.Fatalf("read key: %v", err)
		}
		var out bytes.Buffer
		if err := run([]string{"-pubkey"}, bytes.NewReader(keyData), &out, io.Discard); err != nil {
			t.Fatalf("pubkey (passphrase %q) failed: %v", passphrase, err)
		}
		if out.String() != string(ssh.MarshalAuthorizedKey(pub)) {
			t.Fatalf("unexpected public key: %q", out.String())
		}
	}

	if err := run([]string{"-pubkey"}, strings.NewReader("not a key"), io.Discard, io.Discard); err == nil {
		t.Fatal("expected error for invalid key")
	}
}

func TestStrictHostKeyRejection(t *testing.T) {
	host, port, _, cleanup := startTestSSHServer(t, testServerOpts{
		expectedUser:     "backup",
		expectedPassword: "pw",
	})
	defer cleanup()

	// Empty known_hosts must reject unknown server.
	knownHosts := filepath.Join(t.TempDir(), "known_hosts")
	if err := os.WriteFile(knownHosts, nil, 0o600); err != nil {
		t.Fatalf("write empty known_hosts: %v", err)
	}

	t.Setenv("RESTOID_SSH_PASSWORD", "pw")
	err := run(
		[]string{"-host", host, "-port", port, "-user", "backup", "-known-hosts", knownHosts},
		strings.NewReader(""),
		io.Discard,
		io.Discard,
	)
	if err == nil {
		t.Fatal("expected error for untrusted host key, got nil")
	}
	if !strings.Contains(err.Error(), "host key verification failed") {
		t.Fatalf("expected host key verification error, got: %v", err)
	}
}

func TestRemoteNonZeroExitStatusPropagated(t *testing.T) {
	host, port, _, cleanup := startTestSSHServer(t, testServerOpts{
		expectedUser:     "backup",
		expectedPassword: "pw",
		exitStatus:       42,
	})
	defer cleanup()

	knownHosts := filepath.Join(t.TempDir(), "known_hosts")
	if err := run([]string{"-probe", "-host", host, "-port", port, "-known-hosts", knownHosts}, strings.NewReader(""), io.Discard, io.Discard); err != nil {
		t.Fatalf("probe failed: %v", err)
	}

	t.Setenv("RESTOID_SSH_PASSWORD", "pw")
	err := run(
		[]string{"-host", host, "-port", port, "-user", "backup", "-known-hosts", knownHosts},
		strings.NewReader("payload"),
		io.Discard,
		io.Discard,
	)
	if err == nil {
		t.Fatal("expected error for non-zero remote exit-status, got nil")
	}
	if !strings.Contains(err.Error(), "status 42") {
		t.Fatalf("expected exit status 42 in error, got: %v", err)
	}
}

func TestSftpShutdownDoesNotStallWithoutExitStatus(t *testing.T) {
	host, port, _, cleanup := startTestSSHServer(t, testServerOpts{
		expectedUser:     "backup",
		expectedPassword: "pw",
		sftpHandler: func(ch ssh.Channel, in <-chan *ssh.Request) {
			data, _ := io.ReadAll(ch)
			_, _ = fmt.Fprintf(ch, "echo:%s", string(data))
			// Signal EOF on stdout/stderr without sending exit-status and wait for client channel close.
			_ = ch.CloseWrite()
			for range in {
			}
		},
	})
	defer cleanup()

	knownHosts := filepath.Join(t.TempDir(), "known_hosts")
	if err := run([]string{"-probe", "-host", host, "-port", port, "-known-hosts", knownHosts}, strings.NewReader(""), io.Discard, io.Discard); err != nil {
		t.Fatalf("probe failed: %v", err)
	}

	t.Setenv("RESTOID_SSH_PASSWORD", "pw")
	var out bytes.Buffer
	start := time.Now()
	err := run(
		[]string{"-host", host, "-port", port, "-user", "backup", "-known-hosts", knownHosts},
		strings.NewReader("no-exit-status"),
		&out,
		io.Discard,
	)
	elapsed := time.Since(start)
	t.Logf("shutdown without exit-status elapsed=%v", elapsed)
	if err != nil {
		t.Fatalf("unexpected error: %v", err)
	}
	if out.String() != "echo:no-exit-status" {
		t.Fatalf("unexpected stdout: %q", out.String())
	}
	if elapsed > 750*time.Millisecond {
		t.Fatalf("expected fast shutdown without 2s stall, took %v", elapsed)
	}
}

func TestSftpShutdownWithOpenStdinDoesNotStall(t *testing.T) {
	host, port, _, cleanup := startTestSSHServer(t, testServerOpts{
		expectedUser:     "backup",
		expectedPassword: "pw",
		sftpHandler: func(ch ssh.Channel, in <-chan *ssh.Request) {
			_, _ = io.WriteString(ch, "early-eof")
			_ = ch.CloseWrite()
			// Wait until client closes the channel.
			_, _ = io.Copy(io.Discard, ch)
		},
	})
	defer cleanup()

	knownHosts := filepath.Join(t.TempDir(), "known_hosts")
	if err := run([]string{"-probe", "-host", host, "-port", port, "-known-hosts", knownHosts}, strings.NewReader(""), io.Discard, io.Discard); err != nil {
		t.Fatalf("probe failed: %v", err)
	}

	t.Setenv("RESTOID_SSH_PASSWORD", "pw")
	pr, pw := io.Pipe()
	defer pw.Close()

	var out bytes.Buffer
	start := time.Now()
	err := run(
		[]string{"-host", host, "-port", port, "-user", "backup", "-known-hosts", knownHosts},
		pr,
		&out,
		io.Discard,
	)
	elapsed := time.Since(start)
	t.Logf("shutdown with open stdin elapsed=%v", elapsed)
	if err != nil {
		t.Fatalf("unexpected error: %v", err)
	}
	if out.String() != "early-eof" {
		t.Fatalf("unexpected stdout: %q", out.String())
	}
	if elapsed > 750*time.Millisecond {
		t.Fatalf("expected fast shutdown without 2s stall, took %v", elapsed)
	}
}

func TestRemoteDelayedNonZeroExitStatusPropagated(t *testing.T) {
	host, port, _, cleanup := startTestSSHServer(t, testServerOpts{
		expectedUser:     "backup",
		expectedPassword: "pw",
		sftpHandler: func(ch ssh.Channel, _ <-chan *ssh.Request) {
			data, _ := io.ReadAll(ch)
			_, _ = fmt.Fprintf(ch, "echo:%s", string(data))
			_ = ch.CloseWrite()
			time.Sleep(10 * time.Millisecond)
			_, _ = ch.SendRequest("exit-status", false, ssh.Marshal(struct{ Status uint32 }{17}))
		},
	})
	defer cleanup()

	knownHosts := filepath.Join(t.TempDir(), "known_hosts")
	if err := run([]string{"-probe", "-host", host, "-port", port, "-known-hosts", knownHosts}, strings.NewReader(""), io.Discard, io.Discard); err != nil {
		t.Fatalf("probe failed: %v", err)
	}

	t.Setenv("RESTOID_SSH_PASSWORD", "pw")
	err := run(
		[]string{"-host", host, "-port", port, "-user", "backup", "-known-hosts", knownHosts},
		strings.NewReader("delayed-exit"),
		io.Discard,
		io.Discard,
	)
	if err == nil {
		t.Fatal("expected error for delayed non-zero exit-status, got nil")
	}
	if !strings.Contains(err.Error(), "status 17") {
		t.Fatalf("expected exit status 17 in error, got: %v", err)
	}
}

func TestRemoteLateNonZeroExitStatusAfterChannelClose(t *testing.T) {
	host, port, _, cleanup := startTestSSHServer(t, testServerOpts{
		expectedUser:     "backup",
		expectedPassword: "pw",
		sftpHandler: func(ch ssh.Channel, _ <-chan *ssh.Request) {
			_, _ = io.ReadAll(ch)
			_ = ch.CloseWrite()
			time.Sleep(100 * time.Millisecond)
			_, _ = ch.SendRequest("exit-status", false, ssh.Marshal(struct{ Status uint32 }{17}))
		},
	})
	defer cleanup()

	knownHosts := filepath.Join(t.TempDir(), "known_hosts")
	if err := run([]string{"-probe", "-host", host, "-port", port, "-known-hosts", knownHosts}, strings.NewReader(""), io.Discard, io.Discard); err != nil {
		t.Fatalf("probe failed: %v", err)
	}

	t.Setenv("RESTOID_SSH_PASSWORD", "pw")
	err := run(
		[]string{"-host", host, "-port", port, "-user", "backup", "-known-hosts", knownHosts},
		strings.NewReader("late-exit"),
		io.Discard,
		io.Discard,
	)
	if err == nil {
		t.Fatal("expected error for late non-zero exit-status, got nil")
	}
	if !strings.Contains(err.Error(), "status 17") {
		t.Fatalf("expected exit status 17 in error, got: %v", err)
	}
}

func TestRemoteLateExitSignalAfterChannelClose(t *testing.T) {
	host, port, _, cleanup := startTestSSHServer(t, testServerOpts{
		expectedUser:     "backup",
		expectedPassword: "pw",
		sftpHandler: func(ch ssh.Channel, _ <-chan *ssh.Request) {
			_, _ = io.ReadAll(ch)
			_ = ch.CloseWrite()
			time.Sleep(100 * time.Millisecond)
			_, _ = ch.SendRequest("exit-signal", false, ssh.Marshal(struct {
				Signal string
				Core   bool
				Msg    string
				Lang   string
			}{Signal: "TERM"}))
		},
	})
	defer cleanup()

	knownHosts := filepath.Join(t.TempDir(), "known_hosts")
	if err := run([]string{"-probe", "-host", host, "-port", port, "-known-hosts", knownHosts}, strings.NewReader(""), io.Discard, io.Discard); err != nil {
		t.Fatalf("probe failed: %v", err)
	}

	t.Setenv("RESTOID_SSH_PASSWORD", "pw")
	err := run(
		[]string{"-host", host, "-port", port, "-user", "backup", "-known-hosts", knownHosts},
		strings.NewReader("late-signal"),
		io.Discard,
		io.Discard,
	)
	if err == nil {
		t.Fatal("expected error for late exit-signal, got nil")
	}
	if !strings.Contains(err.Error(), "signal TERM") {
		t.Fatalf("expected signal TERM in error, got: %v", err)
	}
}

func TestSftpConcurrentStdinWritesWithEarlyServerEOFHasNoRace(t *testing.T) {
	host, port, _, cleanup := startTestSSHServer(t, testServerOpts{
		expectedUser:     "backup",
		expectedPassword: "pw",
		sftpHandler: func(ch ssh.Channel, _ <-chan *ssh.Request) {
			_, _ = io.WriteString(ch, "early-eof")
			_ = ch.CloseWrite()
			_, _ = io.Copy(io.Discard, ch)
		},
	})
	defer cleanup()

	knownHosts := filepath.Join(t.TempDir(), "known_hosts")
	if err := run([]string{"-probe", "-host", host, "-port", port, "-known-hosts", knownHosts}, strings.NewReader(""), io.Discard, io.Discard); err != nil {
		t.Fatalf("probe failed: %v", err)
	}

	t.Setenv("RESTOID_SSH_PASSWORD", "pw")
	pr, pw := io.Pipe()
	doneWriting := make(chan struct{})
	go func() {
		defer close(doneWriting)
		defer pw.Close()
		chunk := []byte("concurrent-stdin-payload\n")
		for i := 0; i < 64; i++ {
			if _, err := pw.Write(chunk); err != nil {
				return
			}
			time.Sleep(time.Millisecond)
		}
	}()

	var out bytes.Buffer
	err := run(
		[]string{"-host", host, "-port", port, "-user", "backup", "-known-hosts", knownHosts},
		pr,
		&out,
		io.Discard,
	)
	_ = pr.Close()
	<-doneWriting
	if err != nil {
		t.Fatalf("unexpected error: %v", err)
	}
	if out.String() != "early-eof" {
		t.Fatalf("unexpected stdout: %q", out.String())
	}
}

func TestSftpShutdownWithBlockedStdinExceedingWindowDoesNotHang(t *testing.T) {
	host, port, _, cleanup := startTestSSHServer(t, testServerOpts{
		expectedUser:     "backup",
		expectedPassword: "pw",
		sftpHandler: func(ch ssh.Channel, in <-chan *ssh.Request) {
			// Do NOT drain stdin; send stdout EOF and wait for client channel close.
			_, _ = io.WriteString(ch, "early-eof")
			_ = ch.CloseWrite()
			for range in {
			}
		},
	})
	defer cleanup()

	knownHosts := filepath.Join(t.TempDir(), "known_hosts")
	if err := run([]string{"-probe", "-host", host, "-port", port, "-known-hosts", knownHosts}, strings.NewReader(""), io.Discard, io.Discard); err != nil {
		t.Fatalf("probe failed: %v", err)
	}

	t.Setenv("RESTOID_SSH_PASSWORD", "pw")
	// 4 MiB exceeds golang.org/x/crypto/ssh's default 2 MiB channel window, so ch.Write blocks.
	largeStdin := bytes.NewReader(bytes.Repeat([]byte("A"), 4*1024*1024))
	var out bytes.Buffer
	start := time.Now()
	err := run(
		[]string{"-host", host, "-port", port, "-user", "backup", "-known-hosts", knownHosts},
		largeStdin,
		&out,
		io.Discard,
	)
	elapsed := time.Since(start)
	t.Logf("shutdown with 4 MiB blocked stdin elapsed=%v", elapsed)
	if err != nil {
		t.Fatalf("unexpected error: %v", err)
	}
	if out.String() != "early-eof" {
		t.Fatalf("unexpected stdout: %q", out.String())
	}
	if elapsed > 1200*time.Millisecond {
		t.Fatalf("expected bounded shutdown when stdin blocks on peer window, took %v", elapsed)
	}
}
